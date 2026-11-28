package tz.com.microfinace.delinquency.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.delinquency.entities.*;
import tz.com.microfinace.delinquency.repositories.*;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DelinquencyServiceTest {
    private final UUID tenantId = UUID.randomUUID(), loanId = UUID.randomUUID(), customerId = UUID.randomUUID(), branch = UUID.randomUUID(), officer = UUID.randomUUID();
    private final AuthContext collector = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final CollectionSettingsRepository settingsRepository = mock(CollectionSettingsRepository.class);
    private final DelinquencyCaseRepository caseRepository = mock(DelinquencyCaseRepository.class);
    private final CollectionActionRepository actionRepository = mock(CollectionActionRepository.class);
    private final PromiseToPayRepository promiseRepository = mock(PromiseToPayRepository.class);
    private final SavingsOffsetRepository offsetRepository = mock(SavingsOffsetRepository.class);
    private final LoanPortfolio loans = mock(LoanPortfolio.class);
    private final LoanService loanService = mock(LoanService.class);
    private final SavingsDirectory savings = mock(SavingsDirectory.class);
    private final Notifier notifier = mock(Notifier.class);
    private final OfferSms sms = mock(OfferSms.class);
    private final Map<UUID, DelinquencyCase> cases = new LinkedHashMap<>();
    private final Map<UUID, CollectionAction> actions = new LinkedHashMap<>();
    private final Map<UUID, PromiseToPay> promises = new LinkedHashMap<>();
    private final Map<UUID, SavingsOffset> offsets = new LinkedHashMap<>();
    private final CollectionSettings settings = new CollectionSettings();
    private DelinquencyService service;
    private int dpd = 12;
    private BigDecimal paid = BigDecimal.ZERO;

    @BeforeEach
    void setUp() {
        settings.setTenantId(tenantId);
        settings.setContactFromHour(0);
        settings.setContactToHour(24);
        settings.setContactOnSunday(true);
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.of(settings));
        store(caseRepository, cases);
        store(actionRepository, actions);
        when(actionRepository.findByCaseIdOrderByAt(any())).thenAnswer(inv -> actions.values().stream().filter(a -> a.getCaseId().equals(inv.getArgument(0))).toList());
        store(promiseRepository, promises);
        store(offsetRepository, offsets);
        when(caseRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(cases.get(inv.getArgument(0))));
        when(caseRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(cases.get(inv.getArgument(0))));
        when(caseRepository.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> cases.values().stream().filter(c -> c.getStatus() == inv.getArgument(1)).toList());
        when(promiseRepository.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> promises.values().stream().filter(p -> p.getStatus() == inv.getArgument(1)).toList());
        when(promiseRepository.findByCaseIdOrderByMadeAt(any())).thenAnswer(inv -> promises.values().stream().filter(p -> p.getCaseId().equals(inv.getArgument(0))).toList());
        when(actionRepository.countByCaseIdAndTypeInAndAtAfter(any(), any(), any())).thenAnswer(inv -> actions.values().stream()
                .filter(a -> a.getCaseId().equals(inv.getArgument(0)) && ((Collection<?>) inv.getArgument(1)).contains(a.getType()) && a.getAt().isAfter(inv.getArgument(2))).count());
        when(offsetRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(offsets.get(inv.getArgument(0))));
        when(loans.overdueLoans(tenantId)).thenAnswer(inv -> dpd == 0 ? List.of() : List.of(new LoanPortfolio.Overdue(loanId, "LN-1", customerId, branch, officer, "TZS", dpd,
                new BigDecimal("180000"), new BigDecimal("900000"))));
        when(loans.status(tenantId, loanId)).thenReturn(Optional.of("ACTIVE"));
        when(loans.repaidSince(eq(tenantId), eq(loanId), any())).thenAnswer(inv -> paid);
        when(loans.guarantors(tenantId, loanId)).thenReturn(List.of(new LoanPortfolio.GuarantorContact("Said Ali", "+255754000999", "Brother", new BigDecimal("250000"))));
        CustomerService customers = mock(CustomerService.class);
        when(customers.getContact(tenantId, customerId)).thenReturn(new CustomerContactView(customerId, "CU-1", "Asha Juma", "Asha", "+255712000001", null, "sw", CustomerStatus.ACTIVE));
        TenantService tenants = mock(TenantService.class);
        TenantResponse t = new TenantResponse();
        t.setLegalName("Ziwa SACCOS");
        when(tenants.getTenant(tenantId)).thenReturn(t);
        when(tenants.getSettings(tenantId)).thenReturn(new TenantSettingsDto());
        when(sms.configured()).thenReturn(true);
        service = new DelinquencyService(settingsRepository, caseRepository, actionRepository, promiseRepository, offsetRepository, loans, loanService, savings,
                customers, tenants, notifier, sms);
    }

    @Test
    void casesOpenMoveBucketWithANoticeAndCureWhenTheArrearsAreCleared() {
        LocalDate day = LocalDate.of(2026, 11, 10);
        assertThat(service.daily(tenantId, day, null)).startsWith("1 case(s) opened");
        DelinquencyCase c = cases.values().iterator().next();
        assertThat(c.getBucket()).isEqualTo(Bucket.B1_30);
        assertThat(c.getAssignedTo()).as("no bucket owners: the loan officer").isEqualTo(officer);
        assertThat(c.getPriorityScore()).isEqualTo(12 + 20);

        UUID collectorA = UUID.randomUUID(), collectorB = UUID.randomUUID();
        settings.getBucketOwners().put(Bucket.B31_60, collectorA + "," + collectorB);
        when(caseRepository.countByTenantIdAndStatusAndAssignedTo(tenantId, CaseStatus.OPEN, collectorA)).thenReturn(5L);
        dpd = 35;
        service.daily(tenantId, day.plusDays(23), null);
        assertThat(c.getBucket()).isEqualTo(Bucket.B31_60);
        assertThat(c.getAssignedTo()).as("the least-loaded collector of the bucket").isEqualTo(collectorB);
        verify(notifier).notify(eq(tenantId), eq(customerId), eq(NotificationEvent.COLLECTION_NOTICE_30), any(), argThat(m -> "35".equals(m.get("daysOverdue"))));

        dpd = 0;
        assertThat(service.daily(tenantId, day.plusDays(30), null)).contains("1 cured");
        assertThat(c.getStatus()).isEqualTo(CaseStatus.CURED);
        assertThat(c.getWorstBucket()).isEqualTo(Bucket.B31_60);
    }

    @Test
    void aBrokenPromiseEscalatesAndAKeptOneIsRecognised() {
        service.daily(tenantId, LocalDate.now(), null);
        DelinquencyCase c = cases.values().iterator().next();
        int before = c.getPriorityScore();
        assertThatThrownBy(() -> service.promise(c.getId(), new DelinquencyService.PromiseRequest(new BigDecimal("50000"), LocalDate.now().plusDays(40)), collector))
                .hasMessageContaining("within the next 30 days");
        PromiseToPay p = service.promise(c.getId(), new DelinquencyService.PromiseRequest(new BigDecimal("50000"), LocalDate.now()), collector);

        service.daily(tenantId, LocalDate.now().plusDays(3), null);
        assertThat(p.getStatus()).isEqualTo(PromiseToPay.Status.BROKEN);
        assertThat(c.getBrokenPromises()).isEqualTo(1);
        assertThat(c.getPriorityScore()).isEqualTo(before + 25);

        PromiseToPay second = service.promise(c.getId(), new DelinquencyService.PromiseRequest(new BigDecimal("50000"), LocalDate.now().plusDays(5)), collector);
        paid = new BigDecimal("60000");
        service.daily(tenantId, LocalDate.now().plusDays(1), null);
        assertThat(second.getStatus()).isEqualTo(PromiseToPay.Status.KEPT);
    }

    @Test
    void contactsRespectTheCapsAndHoursAndVisitsNeedGps() {
        service.daily(tenantId, LocalDate.now(), null);
        UUID id = cases.keySet().iterator().next();
        assertThatThrownBy(() -> service.act(id, new DelinquencyService.ActionRequest(CollectionAction.Type.VISIT, CollectionAction.Outcome.PROMISE, "met", null, null), collector))
                .hasMessageContaining("GPS");
        service.act(id, new DelinquencyService.ActionRequest(CollectionAction.Type.CALL, CollectionAction.Outcome.NO_ANSWER, null, null, null), collector);
        service.act(id, new DelinquencyService.ActionRequest(CollectionAction.Type.VISIT, CollectionAction.Outcome.PROMISE, "at the shop",
                new BigDecimal("-2.516"), new BigDecimal("32.900")), collector);
        assertThatThrownBy(() -> service.act(id, new DelinquencyService.ActionRequest(CollectionAction.Type.CALL, CollectionAction.Outcome.REFUSED, null, null, null), collector))
                .hasMessageContaining("already contacted 2 time(s) today");

        int h = ZonedDateTime.now(ZoneId.of("Africa/Dar_es_Salaam")).getHour();
        settings.setContactFromHour(h < 22 ? h + 1 : 0);
        settings.setContactToHour(h < 22 ? h + 2 : 1);
        settings.setMaxContactsPerDay(5);
        assertThatThrownBy(() -> service.act(id, new DelinquencyService.ActionRequest(CollectionAction.Type.CALL, CollectionAction.Outcome.REFUSED, null, null, null), collector))
                .hasMessageContaining("Contact is allowed from");
    }

    @Test
    void lettersGoInOrderGuarantorsAreToldAndOffsetsNeedASecondPerson() {
        service.daily(tenantId, LocalDate.now(), null);
        UUID id = cases.keySet().iterator().next();
        CollectionAction first = service.letter(id, collector);
        assertThat(first.getNotes()).startsWith("BARUA YA KWANZA YA KUDAI").contains("Ndugu Asha Juma", "LN-1", "TZS 180,000");
        assertThatThrownBy(() -> service.letter(id, collector)).hasMessageContaining("The next letter can go from");

        CollectionAction g = service.notifyGuarantors(id, collector);
        verify(sms).send(eq("+255754000999"), argThat(t -> t.contains("Ndugu Said Ali") && t.contains("ulimdhamini Asha Juma")));
        assertThat(g.getNotes()).contains("Said Ali (SMS)");

        UUID account = UUID.randomUUID();
        when(savings.customerOf(tenantId, account)).thenReturn(customerId);
        assertThatThrownBy(() -> service.requestOffset(id, new DelinquencyService.OffsetRequest(account, new BigDecimal("200000"), "lien", null), collector))
                .hasMessageContaining("at most the arrears");
        SavingsOffset o = service.requestOffset(id, new DelinquencyService.OffsetRequest(account, new BigDecimal("100000"), "Compulsory savings per contract clause 9", null), collector);
        assertThatThrownBy(() -> service.decideOffset(o.getId(), true, null, collector)).hasMessage("You cannot approve a change you made");
        UUID savingsTx = UUID.randomUUID();
        when(savings.offsetForLoan(tenantId, account, new BigDecimal("100000"), "LN-1", "OFFSET-" + o.getId(), manager.userId())).thenReturn(savingsTx);
        LoanTransactionResponse repaid = new LoanTransactionResponse();
        repaid.setId(UUID.randomUUID());
        when(loanService.repay(eq(loanId), argThat(r -> r.getChannel() == Channel.SAVINGS_OFFSET && r.getAmount().compareTo(new BigDecimal("100000")) == 0),
                eq("OFFSET:" + o.getId()), eq(manager))).thenReturn(repaid);

        service.decideOffset(o.getId(), true, "Notice given 7 days ago", manager);
        assertThat(o.getStatus()).isEqualTo(SavingsOffset.Status.POSTED);
        assertThat(o.getSavingsTransactionId()).isEqualTo(savingsTx);
        assertThat(o.getLoanTransactionId()).isEqualTo(repaid.getId());

        // BP-28 step 5: the guarantor's own savings, within what they guaranteed
        UUID guarantor = UUID.randomUUID(), guarantorAccount = UUID.randomUUID();
        when(savings.customerOf(tenantId, guarantorAccount)).thenReturn(guarantor);
        when(loans.guarantorLiabilities(tenantId, loanId)).thenReturn(Map.of(guarantor, new BigDecimal("50000")));
        assertThatThrownBy(() -> service.requestOffset(id, new DelinquencyService.OffsetRequest(account, new BigDecimal("10000"), "x", guarantor), collector))
                .hasMessageContaining("not the guarantor's");
        assertThatThrownBy(() -> service.requestOffset(id, new DelinquencyService.OffsetRequest(guarantorAccount, new BigDecimal("60000"), "x", guarantor), collector))
                .hasMessageContaining("liability is 50,000");
        SavingsOffset fromGuarantor = service.requestOffset(id, new DelinquencyService.OffsetRequest(guarantorAccount, new BigDecimal("50000"), "Guarantee invoked", guarantor), collector);
        assertThat(fromGuarantor.getGuarantorCustomerId()).isEqualTo(guarantor);
    }

    @SuppressWarnings("unchecked")
    private static <T extends BaseEntity<UUID>> void store(JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = (T) inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
            map.put(e.getId(), e);
            return e;
        });
    }
}
