package tz.com.microfinace.kyc.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.customer.entities.OnboardingChannel;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.dto.ScreeningResolutionRequest;
import tz.com.microfinace.kyc.dto.WatchlistEntryRequest;
import tz.com.microfinace.kyc.entities.*;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;
import tz.com.microfinace.kyc.repositories.ScreeningResultRepository;
import tz.com.microfinace.kyc.repositories.WatchlistEntryRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScreeningServiceImplTest {
    @Mock WatchlistEntryRepository watchlistRepository;
    @Mock ScreeningResultRepository resultRepository;
    @Mock KycProfileRepository profileRepository;
    @Mock CustomerService customerService;
    @Mock TenantService tenantService;
    @Mock ApplicationEventPublisher eventPublisher;
    ScreeningServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext compliance = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final CustomerKycView asha = new CustomerKycView(UUID.randomUUID(), tenantId, "CU-1", CustomerType.INDIVIDUAL,
            CustomerStatus.PENDING_KYC, "Asha Juma", "Asha", null, "Juma", null, LocalDate.of(1990, 1, 1), IdType.NATIONAL_ID,
            "19900101111110000001", "+255712000001", OnboardingChannel.BRANCH, UUID.randomUUID(), Set.of());

    @BeforeEach
    void setUp() {
        service = new ScreeningServiceImpl(watchlistRepository, resultRepository, profileRepository, customerService, tenantService, eventPublisher);
        ReflectionTestUtils.setField(service, "nameThreshold", 0.88);
        when(resultRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void sameIdNumberAndCloseNamesRaiseAlertsButDifferentBirthDatesDoNot() {
        WatchlistEntry byId = entry("Someone Else", "1990-0101-1111-10000001", null, ListCategory.SANCTION);
        WatchlistEntry byName = entry("JUMA Asha", null, LocalDate.of(1990, 1, 1), ListCategory.PEP);
        WatchlistEntry otherBirthday = entry("Asha Juma", null, LocalDate.of(1975, 6, 30), ListCategory.SANCTION);
        WatchlistEntry stranger = entry("Baraka Mushi", null, null, ListCategory.SANCTION);
        when(watchlistRepository.findApplicable(tenantId)).thenReturn(List.of(byId, byName, otherBirthday, stranger));

        service.screen(asha);

        ArgumentCaptor<ScreeningResult> hits = ArgumentCaptor.forClass(ScreeningResult.class);
        verify(resultRepository, times(2)).save(hits.capture());
        assertThat(hits.getAllValues()).extracting(ScreeningResult::getWatchlistEntryId).containsExactly(byId.getId(), byName.getId());
        assertThat(hits.getAllValues().get(0).getMatchScore()).isEqualByComparingTo("1");
        assertThat(hits.getAllValues()).allSatisfy(h -> {
            assertThat(h.getStatus()).isEqualTo(ScreeningStatus.POTENTIAL);
            assertThat(h.getListVersion()).isEqualTo("2026-11");
        });
    }

    @Test
    void aHitAlreadyRecordedIsNotRaisedAgain() {
        WatchlistEntry e = entry("Asha Juma", null, null, ListCategory.PEP);
        when(watchlistRepository.findApplicable(tenantId)).thenReturn(List.of(e));
        when(resultRepository.existsByCustomerIdAndWatchlistEntryId(asha.id(), e.getId())).thenReturn(true);
        service.screen(asha);
        verify(resultRepository, never()).save(any());
    }

    @Test
    void confirmedSanctionsMatchRejectsTheKyc() {
        KycProfile profile = profile(KycStatus.SUBMITTED, KycTier.STANDARD);
        ScreeningResult hit = alert(ListCategory.SANCTION);
        service.resolve(hit.getId(), new ScreeningResolutionRequest(ScreeningStatus.TRUE_MATCH, "Same person, same passport"), compliance);
        assertThat(profile.getStatus()).isEqualTo(KycStatus.REJECTED);
        assertThat(hit.getReviewedBy()).isEqualTo(compliance.userId());
        verify(customerService).updateKycStatus(tenantId, asha.id(), "REJECTED");
    }

    @Test
    void confirmedPepOnApprovedStandardKycMakesItHighRiskAndDueForReview() {
        KycProfile profile = profile(KycStatus.APPROVED, KycTier.STANDARD);
        ScreeningResult hit = alert(ListCategory.PEP);
        service.resolve(hit.getId(), new ScreeningResolutionRequest(ScreeningStatus.TRUE_MATCH, "District commissioner"), compliance);
        assertThat(profile.isPep()).isTrue();
        assertThat(profile.getRiskLevel()).isEqualTo(RiskLevel.HIGH);
        assertThat(profile.getStatus()).isEqualTo(KycStatus.REVIEW_DUE);
    }

    @Test
    void falsePositiveClearsTheAlertOnlyAndResolvedAlertsCannotChange() {
        KycProfile profile = profile(KycStatus.SUBMITTED, KycTier.STANDARD);
        ScreeningResult hit = alert(ListCategory.SANCTION);
        service.resolve(hit.getId(), new ScreeningResolutionRequest(ScreeningStatus.FALSE_POSITIVE, "Different date of birth on ID"), compliance);
        assertThat(profile.getStatus()).isEqualTo(KycStatus.SUBMITTED);
        assertThatThrownBy(() -> service.resolve(hit.getId(), new ScreeningResolutionRequest(ScreeningStatus.TRUE_MATCH, "x"), compliance))
                .hasMessageContaining("already resolved");
    }

    @Test
    void institutionsKeepTheirOwnListsButNotSanctionsAndChangesTriggerRescreening() {
        when(watchlistRepository.save(any())).thenAnswer(inv -> { WatchlistEntry w = inv.getArgument(0); w.setId(UUID.randomUUID()); return w; });
        WatchlistEntryRequest sanction = new WatchlistEntryRequest("UN_SANCTIONS", "2026-11", ListCategory.SANCTION, "X", null, null, null, null);
        assertThatThrownBy(() -> service.addEntry(sanction, compliance)).hasMessage("Sanctions lists are maintained by the platform");

        WatchlistEntryRequest blacklist = new WatchlistEntryRequest("INTERNAL_BLACKLIST", "2026-11-13", ListCategory.BLACKLIST,
                "Fraud Ster", "id 77", null, null, "Forged payslips");
        assertThat(service.addEntry(blacklist, compliance).getTenantId()).isEqualTo(tenantId);
        verify(eventPublisher).publishEvent(new WatchlistChangedEvent(tenantId, "INTERNAL_BLACKLIST"));

        AuthContext platform = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
        assertThat(service.addEntry(sanction, platform).getTenantId()).isNull();
        when(watchlistRepository.alreadyListed(null, "UN_SANCTIONS", "X", null, null)).thenReturn(true);
        assertThatThrownBy(() -> service.addEntry(sanction, platform)).as("the same person twice on a list").hasMessage("X is already on UN_SANCTIONS");
    }

    private KycProfile profile(KycStatus status, KycTier tier) {
        KycProfile p = new KycProfile();
        p.setTenantId(tenantId);
        p.setCustomerId(asha.id());
        p.setStatus(status);
        p.setTier(tier);
        p.setRiskLevel(RiskLevel.LOW);
        when(profileRepository.findByTenantIdAndCustomerId(tenantId, asha.id())).thenReturn(Optional.of(p));
        return p;
    }

    private ScreeningResult alert(ListCategory category) {
        ScreeningResult r = new ScreeningResult(tenantId, asha.id(), UUID.randomUUID(), "LIST", "v1", category, "Asha Juma",
                java.math.BigDecimal.ONE, ScreeningStatus.POTENTIAL, null, null, null);
        r.setId(UUID.randomUUID());
        when(resultRepository.findByIdAndTenantId(r.getId(), tenantId)).thenReturn(Optional.of(r));
        return r;
    }

    private static WatchlistEntry entry(String name, String idNumber, LocalDate dob, ListCategory category) {
        WatchlistEntry e = new WatchlistEntry(null, "LIST", "2026-11", category, name, idNumber, dob, null, null);
        e.setId(UUID.randomUUID());
        return e;
    }
}
