package tz.com.microfinace.privacy.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.privacy.dto.ConsentDtos.*;
import tz.com.microfinace.privacy.dto.TransferDtos.ApproveDto;
import tz.com.microfinace.privacy.dto.TransferDtos.TransferRequestDto;
import tz.com.microfinace.privacy.entities.*;
import tz.com.microfinace.privacy.repositories.*;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PrivacyServicesTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext dpo = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    private final List<ConsentPurpose> purposes = new ArrayList<>();
    private final List<ConsentText> texts = new ArrayList<>();
    private final List<ConsentRecord> records = new ArrayList<>();
    private final List<Object> events = new ArrayList<>();
    private final ConsentPurposeRepository purposeRepository = mock(ConsentPurposeRepository.class);
    private final ConsentTextRepository textRepository = mock(ConsentTextRepository.class);
    private final ConsentRecordRepository recordRepository = mock(ConsentRecordRepository.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private ConsentService consents;

    @BeforeEach
    void setUp() {
        ApplicationEventPublisher publisher = events::add;
        consents = new ConsentService(purposeRepository, textRepository, recordRepository, customerService, publisher);
        when(customerService.getContact(eq(tenantId), any())).thenReturn(new CustomerContactView(customerId, "CU-1", "Asha Juma", "Asha", "+255754111222",
                null, "sw", CustomerStatus.ACTIVE));
        when(purposeRepository.existsByTenantId(tenantId)).thenAnswer(inv -> !purposes.isEmpty());
        when(purposeRepository.save(any())).thenAnswer(inv -> saved(purposes, inv.getArgument(0)));
        when(purposeRepository.findByTenantIdOrderByCode(tenantId)).thenAnswer(inv -> purposes.stream().sorted(Comparator.comparing(ConsentPurpose::getCode)).toList());
        when(purposeRepository.findByTenantIdAndCode(eq(tenantId), any())).thenAnswer(inv -> purposes.stream().filter(p -> p.getCode().equals(inv.getArgument(1))).findFirst());
        when(textRepository.save(any())).thenAnswer(inv -> saved(texts, inv.getArgument(0)));
        when(textRepository.findFirstByPurposeIdAndLanguageAndEffectiveFromLessThanEqualOrderByVersionNoDesc(any(), any(), any())).thenAnswer(inv ->
                texts.stream().filter(t -> t.getPurposeId().equals(inv.getArgument(0)) && t.getLanguage().equals(inv.getArgument(1)))
                        .max(Comparator.comparingInt(ConsentText::getVersionNo)));
        when(textRepository.findFirstByPurposeIdAndLanguageOrderByVersionNoDesc(any(), any())).thenAnswer(inv ->
                texts.stream().filter(t -> t.getPurposeId().equals(inv.getArgument(0)) && t.getLanguage().equals(inv.getArgument(1)))
                        .max(Comparator.comparingInt(ConsentText::getVersionNo)));
        when(textRepository.existsByPurposeIdAndLanguageAndMaterialTrueAndVersionNoGreaterThanAndEffectiveFromLessThanEqual(any(), any(), anyInt(), any()))
                .thenAnswer(inv -> texts.stream().anyMatch(t -> t.getPurposeId().equals(inv.getArgument(0)) && t.getLanguage().equals(inv.getArgument(1))
                        && t.isMaterial() && t.getVersionNo() > inv.<Integer>getArgument(2)));
        when(recordRepository.save(any())).thenAnswer(inv -> {
            ConsentRecord r = inv.getArgument(0);
            r.setCreatedAt(LocalDateTime.now().plusNanos(records.size() * 1000L));
            return saved(records, r);
        });
        when(recordRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId)).thenAnswer(inv -> {
            List<ConsentRecord> all = new ArrayList<>(records);
            Collections.reverse(all);
            return all;
        });
        when(recordRepository.findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(eq(tenantId), eq(customerId), any())).thenAnswer(inv ->
                records.stream().filter(r -> r.getPurposeCode().equals(inv.getArgument(2))).reduce((a, b) -> b));
    }

    @Test
    void consentIsGrantedWithEvidenceWithdrawnAndAskedAgainAfterAMaterialChange() {
        assertThat(consents.allows(tenantId, customerId, "MARKETING")).isFalse();
        assertThat(consents.allows(tenantId, customerId, "LOAN_SERVICING")).as("contractual: no consent needed").isTrue();

        assertThatThrownBy(() -> consents.record(customerId, new ConsentRequest("MARKETING", Decision.GRANT, ConsentChannel.BRANCH, null, null), officer))
                .hasMessageContaining("evidence");
        assertThatThrownBy(() -> consents.record(customerId, new ConsentRequest("LOAN_SERVICING", Decision.WITHDRAW, ConsentChannel.BRANCH, null, null), officer))
                .hasMessageContaining("not on consent");
        var states = consents.record(customerId, new ConsentRequest("MARKETING", Decision.GRANT, ConsentChannel.BRANCH, "signed form F-12", null), officer);
        assertThat(states).filteredOn(s -> s.purpose().equals("MARKETING")).singleElement()
                .satisfies(s -> assertThat(s.allowed()).isTrue()).satisfies(s -> assertThat(s.textVersion()).isEqualTo(1));
        assertThat(records.get(0).getLanguage()).as("customer's language").isEqualTo("sw");
        assertThat(consents.allows(tenantId, customerId, "MARKETING")).isTrue();

        consents.addText("MARKETING", new TextRequest("sw", "Maandishi mapya ya matangazo", true, null), officer);
        assertThat(consents.allows(tenantId, customerId, "MARKETING")).as("renewal due after a material change").isFalse();
        consents.record(customerId, new ConsentRequest("MARKETING", Decision.GRANT, ConsentChannel.MOBILE_APP, null, null), officer);
        assertThat(consents.allows(tenantId, customerId, "MARKETING")).isTrue();

        consents.record(customerId, new ConsentRequest("MARKETING", Decision.WITHDRAW, ConsentChannel.USSD, "USSD session 88", null), officer);
        assertThat(consents.allows(tenantId, customerId, "MARKETING")).isFalse();
        assertThat(events).filteredOn(e -> e instanceof ConsentChanged c && c.type().equals("CONSENT_WITHDRAWN")).hasSize(1);
        assertThat(consents.history(customerId, officer)).extracting(ConsentHistory::status)
                .containsExactly(ConsentStatus.WITHDRAWN, ConsentStatus.GRANTED, ConsentStatus.GRANTED); // newest first
    }

    @Test
    void anExpiredConsentNoLongerAllowsUse() {
        consents.record(customerId, new ConsentRequest("CREDIT_BUREAU", Decision.GRANT, ConsentChannel.BRANCH, "form", "en"), officer);
        assertThat(consents.allows(tenantId, customerId, "CREDIT_BUREAU")).isTrue();
        records.get(records.size() - 1).setExpiresAt(LocalDateTime.now().minusDays(1));
        assertThat(consents.allows(tenantId, customerId, "CREDIT_BUREAU")).isFalse();
        assertThat(consents.states(customerId, officer)).filteredOn(s -> s.purpose().equals("CREDIT_BUREAU")).singleElement()
                .satisfies(s -> assertThat(s.status()).isEqualTo(ConsentStatus.EXPIRED));
    }

    @Test
    void erasureIsBlockedByAnActiveRelationshipRetentionOrAHold() {
        RetentionRuleRepository rules = mock(RetentionRuleRepository.class);
        LegalHoldRepository holds = mock(LegalHoldRepository.class);
        SavingsDirectory savings = mock(SavingsDirectory.class);
        LoanPortfolio loans = mock(LoanPortfolio.class);
        RetentionService retention = new RetentionService(rules, holds, mock(PurgeRunRepository.class), customerService, savings, loans, consents,
                mock(org.springframework.transaction.PlatformTransactionManager.class));
        when(rules.findByTenantIdAndRecordType(any(), any())).thenReturn(Optional.empty());
        when(loans.activeLoansOf(tenantId, customerId)).thenReturn(List.of(UUID.randomUUID()));
        when(savings.openAccountsOf(tenantId, customerId)).thenReturn(List.of());
        assertThat(retention.assess(tenantId, customerId).reasons()).anyMatch(r -> r.contains("1 running loan"));

        when(loans.activeLoansOf(tenantId, customerId)).thenReturn(List.of());
        when(customerService.closedOn(tenantId, customerId)).thenReturn(LocalDate.now().minusYears(2));
        RetentionService.Assessment a = retention.assess(tenantId, customerId);
        assertThat(a.allowed()).isFalse();
        assertThat(a.retainUntil()).isEqualTo(LocalDate.now().minusYears(2).plusMonths(120));

        when(customerService.closedOn(tenantId, customerId)).thenReturn(LocalDate.now().minusYears(11));
        assertThat(retention.assess(tenantId, customerId).allowed()).isTrue();
        when(holds.held(tenantId, customerId)).thenReturn(true);
        assertThat(retention.assess(tenantId, customerId).reasons()).containsExactly("a legal hold is in place");

        assertThatThrownBy(() -> retention.setRule(RecordType.CUSTOMER_RECORD, 60, null, officer)).hasMessageContaining("at least 120 months");

        LegalHold hold = new LegalHold();
        hold.setTenantId(tenantId);
        hold.setCreatedBy(officer.userId());
        when(holds.findByIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.of(hold));
        assertThatThrownBy(() -> retention.releaseHold(UUID.randomUUID(), "case closed", officer)).hasMessage("You cannot approve a change you made");
        when(holds.save(any())).thenAnswer(inv -> inv.getArgument(0));
        assertThat(retention.releaseHold(UUID.randomUUID(), "case closed", dpo).active()).isFalse();
    }

    @Test
    void transfersAbroadNeedAnApprovedUnexpiredRegisterEntry() {
        TransferRequestRepository repo = mock(TransferRequestRepository.class);
        TenantService tenants = mock(TenantService.class);
        AuditWriter audit = mock(AuditWriter.class);
        TransferService transfers = new TransferService(repo, tenants, audit);
        TenantResponse t = new TenantResponse();
        t.setCountryCode("TZ");
        when(tenants.getTenant(tenantId)).thenReturn(t);
        List<TransferRequest> register = new ArrayList<>();
        when(repo.save(any())).thenAnswer(inv -> saved(register, inv.getArgument(0)));
        when(repo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> register.stream().filter(x -> x.getId().equals(inv.getArgument(0))).findFirst());
        when(repo.findByTenantIdAndRecipientCodeAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> register.stream()
                .filter(x -> x.getRecipientCode().equals(inv.getArgument(1)) && x.getStatus() == inv.getArgument(2)).toList());

        transfers.allow(tenantId, "local-sms", "TZ", 10, "reminders"); // domestic
        assertThatThrownBy(() -> transfers.allow(tenantId, "cloud-scoring", "IE", 10, "scoring")).hasMessageContaining("transfer register");
        verify(audit).write(argThat(e -> e.action().equals("RESIDENCY_VIOLATION_BLOCKED")));

        TransferRequest req = transfers.request(new TransferRequestDto("cloud-scoring", "Scoring Ltd", "IE", "phone, transactions", "credit scoring",
                "daily", "PDPA s.31 adequacy + contract"), officer);
        assertThatThrownBy(() -> transfers.decide(req.getId(), true, new ApproveDto("PDPC-2026-17", null, LocalDate.now().plusYears(1)), officer))
                .hasMessage("You cannot approve a change you made");
        transfers.decide(req.getId(), true, new ApproveDto("PDPC-2026-17", "Pseudonymised IDs only", LocalDate.now().plusYears(1)), dpo);
        transfers.allow(tenantId, "cloud-scoring", "IE", 10, "scoring");
        assertThat(register.get(0).getTransfersLogged()).isEqualTo(1);
        assertThatThrownBy(() -> transfers.allow(tenantId, "cloud-scoring", "US", 1, "x")).as("other country").hasMessageContaining("transfer register");
        register.get(0).setExpiresOn(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> transfers.allow(tenantId, "cloud-scoring", "IE", 1, "x")).as("expired").hasMessageContaining("transfer register");
    }

    private static <T extends BaseEntity<UUID>> T saved(List<T> list, T e) {
        if (e.getId() == null) {
            e.setId(UUID.randomUUID());
            list.add(e);
        }
        return e;
    }
}
