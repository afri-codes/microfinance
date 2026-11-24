package tz.com.microfinace.tenant.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.tenant.dto.CreateTenantRequest;
import tz.com.microfinace.tenant.dto.FeatureToggleRequest;
import tz.com.microfinace.tenant.dto.TenantBrandingDto;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.entities.*;
import tz.com.microfinace.tenant.repositories.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantServiceImplTest {
    @Mock TenantRepository tenantRepository;
    @Mock SubscriptionPlanRepository planRepository;
    @Mock TenantSettingsRepository settingsRepository;
    @Mock TenantBrandingRepository brandingRepository;
    @Mock TenantFeatureRepository featureRepository;
    @Mock TenantStatusRequestRepository statusRequestRepository;
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks TenantServiceImpl service;

    private final UUID maker = UUID.randomUUID();
    private final UUID checker = UUID.randomUUID();
    private SubscriptionPlan starter;

    @BeforeEach
    void setUp() {
        starter = new SubscriptionPlan();
        starter.setCode("STARTER");
        starter.setTenancyModel(TenancyModel.SHARED_SCHEMA);
        starter.setPrice(BigDecimal.TEN);
        starter.setCurrency("TZS");
        starter.setFeatures(Set.of("SAVINGS", "LOANS"));
    }

    @Test
    void createsAPendingTenantWithItsMakerAndAnnouncesIt() {
        when(tenantRepository.existsByCodeIgnoreCase("mwanga")).thenReturn(false);
        when(planRepository.findByCode("STARTER")).thenReturn(Optional.of(starter));
        when(tenantRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0)));

        TenantResponse created = service.createTenant(request("Mwanga", "TZ", "TZS", "Africa/Dar_es_Salaam"), maker);

        assertThat(created.getCode()).isEqualTo("mwanga");
        assertThat(created.getStatus()).isEqualTo(TenantStatus.PENDING);
        assertThat(created.getCreatedBy()).isEqualTo(maker);
        verify(settingsRepository).save(any(TenantSettings.class));
        verify(brandingRepository).save(any(TenantBranding.class));
        ArgumentCaptor<TenantLifecycleEvent> event = ArgumentCaptor.forClass(TenantLifecycleEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(TenantLifecycleEvent.Type.CREATED);
        assertThat(event.getValue().administrators()).extracting(TenantLifecycleEvent.Administrator::email)
                .containsExactly("asha@mwanga.example", "baraka@mwanga.example");
    }

    @Test
    void rejectsADuplicateCodeWhateverItsCase() {
        when(tenantRepository.existsByCodeIgnoreCase("mwanga")).thenReturn(true);
        assertThatThrownBy(() -> service.createTenant(request("MWANGA", "TZ", "TZS", "Africa/Dar_es_Salaam"), maker))
                .isInstanceOf(AfriException.class).hasMessageContaining("already exists");
        verify(tenantRepository, never()).save(any());
    }

    @Test
    void rejectsUnknownCountryCurrencyOrTimeZone() {
        when(planRepository.findByCode("STARTER")).thenReturn(Optional.of(starter));
        assertThatThrownBy(() -> service.createTenant(request("mwanga", "XX", "TZS", "Africa/Dar_es_Salaam"), maker))
                .hasMessageContaining("Unknown country code XX");
        assertThatThrownBy(() -> service.createTenant(request("mwanga", "TZ", "XYZ", "Africa/Dar_es_Salaam"), maker))
                .hasMessageContaining("Unknown currency XYZ");
        assertThatThrownBy(() -> service.createTenant(request("mwanga", "TZ", "TZS", "Mars/Olympus"), maker))
                .hasMessageContaining("Unknown time zone Mars/Olympus");
        verify(tenantRepository, never()).save(any());
    }

    @Test
    void approvedSuspensionSuspendsTheTenantAndAnnouncesIt() {
        Tenant tenant = activeTenant();
        TenantStatusRequest request = new TenantStatusRequest();
        request.setTenant(tenant);
        request.setAction(StatusAction.SUSPEND);
        request.setReason("Licence revoked");
        request.setStatus(RequestStatus.PENDING_APPROVAL);
        request.setCreatedBy(maker);
        UUID requestId = UUID.randomUUID();
        when(statusRequestRepository.findById(requestId)).thenReturn(Optional.of(request));
        when(statusRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.decideStatusRequest(requestId, true, checker);

        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.SUSPENDED);
        assertThat(tenant.getStatusReason()).isEqualTo("Licence revoked");
        ArgumentCaptor<TenantLifecycleEvent> event = ArgumentCaptor.forClass(TenantLifecycleEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(TenantLifecycleEvent.Type.SUSPENDED);
    }

    @Test
    void secondPendingStatusChangeIsRefused() {
        Tenant tenant = activeTenant();
        when(tenantRepository.findById(tenant.getId())).thenReturn(Optional.of(tenant));
        when(statusRequestRepository.existsByTenantIdAndStatus(tenant.getId(), RequestStatus.PENDING_APPROVAL)).thenReturn(true);
        assertThatThrownBy(() -> service.requestStatusChange(tenant.getId(), StatusAction.SUSPEND, "x", maker))
                .hasMessageContaining("already waiting for approval");
    }

    @Test
    void onlyFeaturesInThePlanCanBeSwitchedOn() {
        Tenant tenant = activeTenant();
        when(tenantRepository.findById(tenant.getId())).thenReturn(Optional.of(tenant));
        assertThatThrownBy(() -> service.setFeature(tenant.getId(), new FeatureToggleRequest("OPEN_BANKING", true)))
                .hasMessageContaining("not part of the STARTER plan");

        when(featureRepository.findByTenantIdAndFeatureCode(tenant.getId(), "LOANS")).thenReturn(Optional.empty());
        TenantFeature saved = new TenantFeature(tenant, "LOANS", true);
        when(featureRepository.findByTenantId(tenant.getId())).thenReturn(List.of(saved));
        assertThat(service.setFeature(tenant.getId(), new FeatureToggleRequest("loans", true)))
                .extracting("featureCode", "enabled")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("LOANS", true), org.assertj.core.groups.Tuple.tuple("SAVINGS", false));
    }

    private Tenant activeTenant() {
        Tenant tenant = new Tenant();
        tenant.setId(UUID.randomUUID());
        tenant.setCode("mwanga");
        tenant.setPlan(starter);
        tenant.setStatus(TenantStatus.ACTIVE);
        tenant.setCreatedBy(maker);
        return tenant;
    }

    private static Tenant withId(Tenant t) {
        t.setId(UUID.randomUUID());
        return t;
    }

    private static CreateTenantRequest request(String code, String country, String currency, String zone) {
        return new CreateTenantRequest(code, "Mwanga Microfinance Ltd", InstitutionType.MFI, "BOT-MFI-0042", "Bank of Tanzania",
                country, "tz-1", "STARTER", "Asha Juma", "ops@mwanga.example", "+255712000001",
                new java.util.ArrayList<>(List.of(new tz.com.microfinace.tenant.dto.AdministratorDto("Asha Juma", "asha@mwanga.example", null),
                        new tz.com.microfinace.tenant.dto.AdministratorDto("Baraka Mushi", "baraka@mwanga.example", null))),
                new TenantSettingsDto(currency, zone, "sw", 1, InterestMethod.DECLINING_BALANCE),
                new TenantBrandingDto(null, "#0B6E4F", null, "MWANGA", null, null));
    }
}
