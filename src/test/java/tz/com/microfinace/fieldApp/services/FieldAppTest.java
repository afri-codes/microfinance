package tz.com.microfinace.fieldApp.services;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.delinquency.services.DelinquencyService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.fieldApp.entities.*;
import tz.com.microfinace.fieldApp.repositories.*;
import tz.com.microfinace.groups.services.GroupService;
import tz.com.microfinace.groups.services.MeetingService;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FieldAppTest {
    final UUID tenantId = UUID.randomUUID(), branch = UUID.randomUUID(), customer = UUID.randomUUID(), loanId = UUID.randomUUID();
    final AuthContext officer = ctx(), supervisor = ctx(), teller = ctx();
    final Map<UUID, FieldDevice> devicesMap = new LinkedHashMap<>();
    final Map<UUID, FieldCashEntry> cash = new LinkedHashMap<>();
    final Map<UUID, SyncOperation> ops = new LinkedHashMap<>();
    final Map<UUID, CashHandover> handovers = new LinkedHashMap<>();
    final Map<UUID, FieldAlert> alerts = new LinkedHashMap<>();
    final Map<UUID, OfficerDay> days = new LinkedHashMap<>();
    final Map<UUID, FieldVisit> visits = new LinkedHashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    BigDecimal outstanding = new BigDecimal("300000");
    String loanStatus = "ACTIVE";
    FieldSettings settings;

    final FieldDeviceRepository deviceRepo = mock(FieldDeviceRepository.class);
    final FieldCashEntryRepository cashRepo = mock(FieldCashEntryRepository.class);
    final SyncOperationRepository opRepo = mock(SyncOperationRepository.class);
    final CashHandoverRepository handoverRepo = mock(CashHandoverRepository.class);
    final FieldAlertRepository alertRepo = mock(FieldAlertRepository.class);
    final OfficerDayRepository dayRepo = mock(OfficerDayRepository.class);
    final FieldVisitRepository visitRepo = mock(FieldVisitRepository.class);
    final FieldSettingsRepository settingsRepo = mock(FieldSettingsRepository.class);
    final CustomerService customers = mock(CustomerService.class);
    final LoanPortfolio portfolio = mock(LoanPortfolio.class);
    final LoanService loanService = mock(LoanService.class);
    final LoanBook loanBook = mock(LoanBook.class);
    final PostingService postingService = mock(PostingService.class);
    final TenantService tenantService = mock(TenantService.class);
    final OfferSms sms = mock(OfferSms.class);

    final DeviceService devices = new DeviceService(deviceRepo);
    final FieldService field = new FieldService(settingsRepo, dayRepo, visitRepo, cashRepo, handoverRepo, alertRepo, devices, customers, portfolio,
            mock(GroupService.class), loanBook, postingService, mock(GlAccountDirectory.class), mock(TellerCash.class), tenantService);
    final SyncService sync = new SyncService(devices, field, opRepo, deviceRepo, visitRepo, cashRepo, customers, portfolio, loanService,
            mock(LoanApplicationService.class), mock(SavingsDirectory.class), mock(SavingsService.class), mock(GroupService.class), mock(MeetingService.class),
            mock(DelinquencyService.class), postingService, mock(GlAccountDirectory.class), sms, mock(PlatformTransactionManager.class));

    FieldAppTest() {
        stub(deviceRepo, devicesMap);
        when(deviceRepo.findByTenantIdAndDeviceId(eq(tenantId), any())).thenAnswer(i -> devicesMap.values().stream().filter(d -> d.getDeviceId().equals(i.getArgument(1))).findFirst());
        when(deviceRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(devicesMap.get(i.getArgument(0))));
        stub(cashRepo, cash);
        when(cashRepo.cashInHand(eq(tenantId), any(), any())).thenAnswer(i -> cash.values().stream().filter(e -> e.getOfficerId().equals(i.getArgument(1)))
                .map(FieldCashEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        when(cashRepo.existsByTenantIdAndReceiptNo(eq(tenantId), any())).thenAnswer(i -> cash.values().stream().anyMatch(e -> i.getArgument(1).equals(e.getReceiptNo())));
        when(cashRepo.findByTenantIdAndOfficerIdAndOccurredAtBetween(eq(tenantId), any(), any(), any())).thenAnswer(i -> cash.values().stream()
                .filter(e -> e.getOfficerId().equals(i.getArgument(1)) && e.getOccurredAt() != null).toList());
        stub(opRepo, ops);
        when(opRepo.findByTenantIdAndClientId(eq(tenantId), any())).thenAnswer(i -> ops.values().stream().filter(o -> o.getClientId().equals(i.getArgument(1))).findFirst());
        when(opRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(ops.get(i.getArgument(0))));
        when(opRepo.findByTenantIdAndStatusOrderByCreatedAt(eq(tenantId), any())).thenAnswer(i -> ops.values().stream().filter(o -> o.getStatus() == i.getArgument(1)).toList());
        stub(handoverRepo, handovers);
        when(handoverRepo.existsByTenantIdAndOfficerIdAndStatus(eq(tenantId), any(), any())).thenAnswer(i -> handovers.values().stream()
                .anyMatch(h -> h.getOfficerId().equals(i.getArgument(1)) && h.getStatus() == i.getArgument(2)));
        when(handoverRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(handovers.get(i.getArgument(0))));
        stub(alertRepo, alerts);
        when(alertRepo.existsByTenantIdAndDedupeKey(eq(tenantId), any())).thenAnswer(i -> alerts.values().stream().anyMatch(a -> a.getDedupeKey().equals(i.getArgument(1))));
        stub(dayRepo, days);
        stub(visitRepo, visits);
        when(settingsRepo.findByTenantId(tenantId)).thenAnswer(i -> Optional.ofNullable(settings));
        when(tenantService.getSettings(tenantId)).thenReturn(new TenantSettingsDto("TZS", null, null, null, null));
        when(customers.openByOfficer(eq(tenantId), any())).thenReturn(List.of(new CustomerProductView(customer, tenantId, "CU-1", "Asha", CustomerType.INDIVIDUAL,
                CustomerStatus.ACTIVE, CustomerSegment.BUSINESS_OWNER, LocalDate.of(1990, 1, 1), branch, officer.userId(), Set.of())));
        when(customers.getContact(eq(tenantId), any())).thenReturn(new CustomerContactView(customer, "CU-1", "Asha", "Asha", "+255754000111", null, "en", CustomerStatus.ACTIVE));
        when(sms.configured()).thenReturn(true);
        when(portfolio.summary(tenantId, loanId)).thenAnswer(i -> Optional.of(new LoanPortfolio.LoanSummary(loanId, "LN-1", customer, "TZS", outstanding, LocalDate.now(), new BigDecimal("50000"))));
        when(portfolio.status(tenantId, loanId)).thenAnswer(i -> Optional.of(loanStatus));
        when(loanBook.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenAnswer(i -> new LoanBook.ChannelLeg("1120", branch, null));
        when(postingService.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
    }

    private FieldDevice device() {
        FieldDevice d = devices.register(new DeviceService.RegisterRequest("android-7781", "ANDROID", "Tecno", null), officer);
        devices.approve(d.getId(), supervisor);
        return d;
    }

    private SyncService.Operation repayment(String clientId, String amount, String receipt, double lat, double lon) {
        return new SyncService.Operation(clientId, "REPAYMENT_COLLECTED", OffsetDateTime.now(), new SyncService.Gps(BigDecimal.valueOf(lat), BigDecimal.valueOf(lon)),
                Map.of("loanId", loanId.toString(), "amount", amount, "receiptNo", receipt));
    }

    @Test
    void aDeviceSyncsOnlyOnceASupervisorApprovesItAndCanBeWipedRemotely() {
        FieldDevice d = devices.register(new DeviceService.RegisterRequest("android-7781", "ANDROID", "Tecno", null), officer);
        assertThat(d.getReceiptPrefix()).matches("D[A-Z2-9]{4}");
        assertThatThrownBy(() -> devices.requireActive("android-7781", officer)).hasMessageContaining("a supervisor approves it first");
        assertThatThrownBy(() -> devices.approve(d.getId(), officer)).hasMessage("You cannot approve a change you made");
        devices.approve(d.getId(), supervisor);
        assertThat(devices.requireActive("android-7781", officer).getStatus()).isEqualTo(FieldDevice.Status.ACTIVE);
        assertThatThrownBy(() -> devices.requireActive("android-7781", supervisor)).hasMessageContaining("bound to another officer");
        devices.revoke(d.getId(), true, "Phone stolen at the market", supervisor);
        assertThatThrownBy(() -> devices.requireActive("android-7781", officer)).hasMessageContaining("WIPE");
        assertThat(devices.wiped("android-7781", officer).getStatus()).isEqualTo(FieldDevice.Status.WIPED);
    }

    @Test
    void anOfflineRepaymentPostsOnceThroughFieldCashAndAConflictIsHeldInDisputeForTheSupervisor() {
        FieldDevice d = device();
        String p = d.getReceiptPrefix();
        SyncService.UploadResponse r = sync.upload(new SyncService.UploadRequest("android-7781", "b1", List.of(repayment("c-1", "45000", p + "-000001", -6.8235, 39.2695))), officer);
        assertThat(r.results()).singleElement().satisfies(x -> assertThat(x.status()).isEqualTo("APPLIED"));
        verify(loanService).repay(eq(loanId), argThat((RepaymentRequest q) -> q.getChannel() == Channel.FIELD_CASH && q.getExternalRef().equals(p + "-000001")), any(), eq(officer));
        sync.upload(new SyncService.UploadRequest("android-7781", "b1", List.of(repayment("c-1", "45000", p + "-000001", -6.8235, 39.2695))), officer);
        verify(loanService, times(1)).repay(any(), any(), any(), any()); // sent again: applied once
        assertThat(field.position(null, officer).cashInHand()).isEqualByComparingTo("45000");

        SyncService.UploadResponse bad = sync.upload(new SyncService.UploadRequest("android-7781", "b2", List.of(
                repayment("c-2", "10000", p + "-000001", -6.8235, 39.2695),
                repayment("c-3", "10000", "OTHER-1", -6.8235, 39.2695))), officer);
        assertThat(bad.results()).extracting(SyncService.Result::status).containsExactly("CONFLICT", "REJECTED");
        assertThat(bad.results().get(0).reason()).startsWith("DUPLICATE_RECEIPT");

        loanStatus = "CLOSED"; // paid off at the branch meanwhile
        SyncService.UploadResponse late = sync.upload(new SyncService.UploadRequest("android-7781", "b3", List.of(repayment("c-4", "30000", p + "-000002", -6.8235, 39.2695))), officer);
        assertThat(late.results()).singleElement().satisfies(x -> {
            assertThat(x.status()).isEqualTo("CONFLICT");
            assertThat(x.reason()).startsWith("LOAN_CLOSED");
        });
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("1160", "2415"));
        assertThat(field.position(null, officer).cashInHand()).as("the cash is real: still with the officer").isEqualByComparingTo("75000");
        assertThat(sync.disputedByCurrency(tenantId)).containsEntry("2415|TZS", new BigDecimal("30000"));

        UUID conflict = ops.values().stream().filter(o -> "c-4".equals(o.getClientId())).findFirst().orElseThrow().getId();
        assertThatThrownBy(() -> sync.resolve(conflict, new SyncService.Resolution("REFUND", null, null, "Given back"), officer)).hasMessage("You cannot approve a change you made");
        sync.resolve(conflict, new SyncService.Resolution("REFUND", null, null, "Customer had paid at the branch; cash given back with the supervisor"), supervisor);
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("2415", "1160"));
        assertThat(field.position(null, officer).cashInHand()).isEqualByComparingTo("45000");
        assertThat(sync.disputedByCurrency(tenantId)).isEmpty();
    }

    @Test
    void theHandoverIsCountedAgainstCollectionsAndAShortageIsChargedBySomeoneElse() {
        settings = new FieldSettings();
        settings.setTenantId(tenantId);
        settings.setCashInHandLimit(new BigDecimal("100000"));
        FieldDevice d = device();
        String p = d.getReceiptPrefix();
        sync.upload(new SyncService.UploadRequest("android-7781", "b1", List.of(repayment("c-1", "60000", p + "-000001", -6.8235, 39.2695),
                repayment("c-2", "60000", p + "-000002", -6.9000, 39.3000))), officer);
        assertThat(alerts.values()).extracting(FieldAlert::getKind).contains(FieldAlert.Kind.CASH_OVER_LIMIT);

        CashHandover h = field.handover(new FieldService.HandoverRequest(new BigDecimal("120000"), Channel.CASH, null), officer);
        assertThatThrownBy(() -> field.handover(new FieldService.HandoverRequest(BigDecimal.TEN, Channel.CASH, null), officer)).hasMessageContaining("already waiting");
        assertThatThrownBy(() -> field.receive(h.getId(), new BigDecimal("115000"), officer)).hasMessage("You cannot approve a change you made");
        field.receive(h.getId(), new BigDecimal("115000"), teller);
        assertThat(h.getStatus()).isEqualTo(CashHandover.Status.VARIANCE_REVIEW);
        assertThat(h.getVariance()).isEqualByComparingTo("-5000");
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("1120", "1160"));
        assertThatThrownBy(() -> field.review(h.getId(), "CHARGE_SHORTAGE", "x", teller)).hasMessage("You cannot approve a change you made");
        field.review(h.getId(), "CHARGE_SHORTAGE", "Officer admits a miscount; to repay from salary", supervisor);
        assertThat(h.getStatus()).isEqualTo(CashHandover.Status.SHORTAGE_CHARGED);
        assertThat(postings).last().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("1310", "1160"));
        assertThat(field.position(null, officer).cashInHand()).isZero();
    }

    @Test
    void manyCustomersPayingAtOnePointRaiseAnAlert() {
        settings = new FieldSettings();
        settings.setTenantId(tenantId);
        settings.setClusterCollections(3);
        FieldDevice d = device();
        List<SyncService.Operation> batch = new ArrayList<>();
        for (int k = 1; k <= 3; k++) {
            UUID other = UUID.randomUUID(), otherLoan = UUID.randomUUID();
            when(portfolio.summary(tenantId, otherLoan)).thenReturn(Optional.of(new LoanPortfolio.LoanSummary(otherLoan, "LN-" + k, other, "TZS", new BigDecimal("90000"), null, null)));
            when(portfolio.status(tenantId, otherLoan)).thenReturn(Optional.of("ACTIVE"));
            batch.add(new SyncService.Operation("k-" + k, "REPAYMENT_COLLECTED", OffsetDateTime.now(), new SyncService.Gps(new BigDecimal("-6.823500"), new BigDecimal("39.269500")),
                    Map.of("loanId", otherLoan.toString(), "amount", "5000", "receiptNo", d.getReceiptPrefix() + "-00000" + k)));
        }
        sync.upload(new SyncService.UploadRequest("android-7781", "b", batch), officer);
        assertThat(alerts.values()).filteredOn(a -> a.getKind() == FieldAlert.Kind.GPS_CLUSTER).singleElement()
                .satisfies(a -> assertThat(a.getDetail()).contains("3 different customers paid within 30 m"));
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }

    @SuppressWarnings("unchecked")
    static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now().plusNanos(map.size() * 1000L));
            map.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(map.get(inv.getArgument(0))));
    }
}
