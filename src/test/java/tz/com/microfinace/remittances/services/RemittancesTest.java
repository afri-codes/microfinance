package tz.com.microfinace.remittances.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.FxBalancer;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.compliance.entities.AmlOutcome;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.services.Webhooks;
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.repositories.RemittancePartnerRepository;
import tz.com.microfinace.remittances.repositories.RemittanceRepository;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.Channel;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RemittancesTest {
    private final UUID tenantId = UUID.randomUUID(), accountId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext teller = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), supervisor = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, Remittance> remittances = new LinkedHashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final SavingsService savings = mock(SavingsService.class);
    private final TransactionMonitor monitor = mock(TransactionMonitor.class);
    private final CustomerRiskDirectory risk = mock(CustomerRiskDirectory.class);
    private final Webhooks webhooks = mock(Webhooks.class);
    private final RemittancePartner partner = new RemittancePartner();
    private Remittances service;

    @BeforeEach
    void setUp() {
        RemittanceRepository rr = mock(RemittanceRepository.class);
        when(rr.save(any())).thenAnswer(i -> { Remittance m = i.getArgument(0); if (m.getId() == null) m.setId(UUID.randomUUID()); if (m.getCreatedAt() == null) m.setCreatedAt(java.time.LocalDateTime.now()); remittances.put(m.getId(), m); return m; });
        when(rr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(remittances.get(i.getArgument(0))));
        when(rr.findByPartnerIdAndDirectionAndReference(any(), any(), any())).thenAnswer(i -> remittances.values().stream()
                .filter(m -> m.getDirection() == i.getArgument(1) && m.getReference().equals(i.getArgument(2))).findFirst());
        when(rr.countByPartnerIdAndDirectionAndR16CompleteFalseAndCreatedAtAfter(any(), any(), any())).thenAnswer(i -> remittances.values().stream().filter(m -> !m.isR16Complete()).count());
        when(rr.findByTenantIdAndStatusIn(eq(tenantId), any())).thenAnswer(i -> remittances.values().stream().filter(m -> ((Collection<?>) i.getArgument(1)).contains(m.getStatus())).toList());
        RemittancePartnerRepository pr = mock(RemittancePartnerRepository.class);
        when(pr.findById(any())).thenReturn(Optional.of(partner));
        when(pr.findByIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.of(partner));
        SavingsDirectory directory = mock(SavingsDirectory.class);
        when(directory.accountIdByNumber(tenantId, "SA-100")).thenReturn(Optional.of(accountId));
        when(directory.customerOf(tenantId, accountId)).thenReturn(customerId);
        when(directory.balance(tenantId, accountId)).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(BigDecimal.TEN, "TZS")));
        CustomerService customers = mock(CustomerService.class);
        when(customers.getForKyc(tenantId, customerId)).thenReturn(new CustomerKycView(customerId, tenantId, "CU-1", null, null, "Neema Mushi", "Neema", null, "Mushi",
                null, LocalDate.of(1990, 3, 4), null, "19900304-1", "+255700", null, null, Set.of()));
        when(savings.deposit(any(), any(), any(), any())).thenAnswer(i -> txn());
        when(savings.withdraw(any(), any(), any(), any())).thenAnswer(i -> txn());
        when(monitor.check(any())).thenReturn(new TransactionMonitor.Decision(AmlOutcome.ALERT, UUID.randomUUID(), 50, List.of("PAYMENT_TRANSPARENCY_GAPS")));
        when(risk.screenName(eq(tenantId), any())).thenReturn(List.of());
        FxRates fx = mock(FxRates.class);
        when(fx.convert(any(), any(), any(), eq("USD"), eq("TZS"))).thenAnswer(i -> {
            BigDecimal amt = i.getArgument(2);
            return new FxRates.Conversion(amt, "USD", amt.multiply(new BigDecimal("2600")), "TZS", new BigDecimal("2600"), new BigDecimal("2650"), BigDecimal.ZERO);
        });
        when(fx.costOf(any(), any(), any(), eq("USD"), eq("TZS"))).thenAnswer(i -> {
            BigDecimal amt = i.getArgument(2);
            return new FxRates.Conversion(amt, "USD", amt.multiply(new BigDecimal("2700")), "TZS", new BigDecimal("2700"), new BigDecimal("2650"), BigDecimal.ZERO);
        });
        FxBalancer balancer = mock(FxBalancer.class);
        when(balancer.balance(any(), any(), any(), any(), any(), any())).thenAnswer(i -> i.getArgument(3));
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        ApiClientRepository clients = mock(ApiClientRepository.class);
        when(clients.findByClientId(any())).thenReturn(Optional.of(new ApiClient()));
        service = new Remittances(pr, rr, savings, directory, mock(LoanService.class), customers, risk, monitor, fx, balancer, posting, mock(GlAccountDirectory.class),
                mock(ReportService.class), clients, webhooks);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", entityManager());
        partner.setId(UUID.randomUUID());
        partner.setTenantId(tenantId);
        partner.setName("Mama Money");
        partner.setCurrencies("USD EUR");
        partner.setClientId("cl_mm");
        partner.setFeeFlat(new BigDecimal("2000"));
        partner.setFeePercent(new BigDecimal("1"));
        partner.setStatus(RemittancePartner.Status.ACTIVE);
    }

    @Test
    void incompleteDataIsHeldAndAskedForAndACompleteRemittanceIsConvertedAndCredited() {
        Remittances.Party originator = new Remittances.Party("John Smith", "GB29NWBK60161331926819", null, null, null, "GB");
        Remittances.Party beneficiary = new Remittances.Party("Neema Mushi", "SA-100", null, null, null, "TZ");
        Remittances.View small = service.receive(partner, new Remittances.Inbound("MM-1", null, new BigDecimal("300"), "USD", originator, beneficiary, "Family support", null));
        assertThat(small.remittance().getStatus()).as("below USD 1,000: names and accounts are enough").isEqualTo(Remittance.Status.CREDITED);
        assertThat(small.remittance().getSettledAmount()).isEqualByComparingTo("780000");
        verify(savings).deposit(eq(accountId), argThat((TransactionRequest t) -> t.getChannel() == Channel.REMITTANCE && t.getAmount().compareTo(new BigDecimal("780000")) == 0),
                eq("REMITTANCE:" + small.remittance().getId()), any());
        assertThat(postings).extracting(PostingService.Posting::eventType).containsExactly("REMITTANCE_RECEIVED", "REMITTANCE_CONVERTED");
        assertThat(service.receive(partner, new Remittances.Inbound("MM-1", null, new BigDecimal("300"), "USD", originator, beneficiary, null, null)).remittance().getId())
                .as("the same reference again").isEqualTo(small.remittance().getId());

        Remittances.View big = service.receive(partner, new Remittances.Inbound("MM-2", null, new BigDecimal("1500"), "USD", originator,
                new Remittances.Party("Peter Otieno", "SA-100", null, null, null, "TZ"), null, null));
        assertThat(big.remittance().getStatus()).isEqualTo(Remittance.Status.HELD_INFORMATION);
        assertThat(big.remittance().getMissingData()).contains("originator address").contains("originator date of birth");
        verify(webhooks).send(any(), eq("remittance.information_requested"), any());
        assertThat(service.balancesByLedgerAccount(tenantId)).containsEntry(LoanBook.REMITTANCES_AWAITING + "|USD", new BigDecimal("1500.00"));

        Remittances.Party full = new Remittances.Party("John Smith", "GB29NWBK60161331926819", "10 High St, Leeds", LocalDate.of(1970, 1, 2), null, "GB");
        Remittances.View still = service.supplement(partner, "MM-2", full, null);
        assertThat(still.remittance().getMissingData()).as("now only the beneficiary's name is wrong").isEqualTo("beneficiary name: it does not match the account holder");
        Remittances.View done = service.supplement(partner, "MM-2", null, beneficiary);
        assertThat(done.remittance().getStatus()).isEqualTo(Remittance.Status.CREDITED);
        assertThat(service.balancesByLedgerAccount(tenantId)).isEmpty();
    }

    @Test
    void aScreeningMatchGoesToComplianceAndASenderThatKeepsLeavingDataOutIsEscalated() {
        when(risk.screenName(tenantId, "Ivan Petrov")).thenReturn(List.of(new CustomerRiskDirectory.NameHit("UN Consolidated", ListCategory.SANCTION, "Ivan PETROV", new BigDecimal("0.97"))));
        Remittances.Party beneficiary = new Remittances.Party("Neema Mushi", "SA-100", null, null, null, "TZ");
        Remittances.View hit = service.receive(partner, new Remittances.Inbound("MM-9", null, new BigDecimal("200"), "EUR",
                new Remittances.Party("Ivan Petrov", "DE89370400440532013000", null, null, null, "DE"), beneficiary, null, null));
        assertThat(hit.remittance().getStatus()).isEqualTo(Remittance.Status.HELD_SCREENING);
        assertThat(hit.remittance().getScreeningNotes()).contains("UN Consolidated");
        verifyNoInteractions(webhooks); // no tipping-off
        service.decide(hit.remittance().getId(), false, "True match: returned and reported", teller);
        assertThat(hit.remittance().getStatus()).isEqualTo(Remittance.Status.RETURNED);
        assertThat(postings.get(postings.size() - 1).lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.REMITTANCES_AWAITING, "1170");

        for (int k = 0; k < 3; k++) {
            service.receive(partner, new Remittances.Inbound("GAP-" + k, null, new BigDecimal("100"), "USD", new Remittances.Party("A Sender", null, null, null, null, "US"),
                    beneficiary, null, null));
        }
        verify(monitor).check(argThat(c -> c.hints().contains("R16_GAPS") && c.counterpartyName().equals("Mama Money")));
        assertThat(remittances.values().stream().filter(Remittance::isEscalated).count()).isEqualTo(1);
    }

    @Test
    void anOutboundRemittanceCarriesTheCustomersKycDataIsApprovedByASecondPersonAndAFailureRefundsTheCustomer() {
        Remittances.Outbound out = new Remittances.Outbound(accountId, partner.getId(), new BigDecimal("100"), "USD",
                new Remittances.Party("Amani Juma", "KE001122", null, null, null, "KE"), "School fees");
        Remittances.View v = service.send(out, teller);
        assertThat(v.originator().name()).isEqualTo("Neema Mushi");
        assertThat(v.originator().address()).isEqualTo("Plot 5, Mwanza, TZ");
        assertThat(v.originator().country()).isEqualTo("KE"); // the institution's country, not a fixed TZ
        assertThat(v.remittance().getFee()).isEqualByComparingTo("4700.00"); // 2,000 + 1% of 270,000
        assertThat(v.remittance().getSettledAmount()).isEqualByComparingTo("274700.00");
        assertThatThrownBy(() -> service.approveOutbound(v.remittance().getId(), true, null, teller)).hasMessage("You cannot approve a change you made");
        service.approveOutbound(v.remittance().getId(), true, null, supervisor);
        assertThat(v.remittance().getStatus()).isEqualTo(Remittance.Status.SENT);
        verify(savings).withdraw(eq(accountId), argThat((TransactionRequest t) -> t.getChannel() == Channel.REMITTANCE && t.getAmount().compareTo(new BigDecimal("274700.00")) == 0),
                any(), any());

        service.outcome(partner, v.remittance().getReference(), false, "Beneficiary account closed");
        assertThat(v.remittance().getStatus()).isEqualTo(Remittance.Status.FAILED);
        verify(savings).deposit(eq(accountId), argThat((TransactionRequest t) -> t.getAmount().compareTo(new BigDecimal("274700.00")) == 0), any(), any());
    }

    private static TransactionResponse txn() {
        TransactionResponse t = new TransactionResponse();
        t.setId(UUID.randomUUID());
        t.setStatus(TransactionStatus.POSTED);
        return t;
    }

    @SuppressWarnings("unchecked")
    private EntityManager entityManager() {
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(inv -> {
            String jpql = inv.getArgument(0);
            TypedQuery<Object> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getSingleResult()).thenReturn(jpql.contains("from Tenant") ? "KE" : "SA-100");
            when(q.getResultList()).thenReturn(jpql.contains("CustomerAddress") ? List.of(new tz.com.microfinace.customer.entities.CustomerAddress(null,
                    tz.com.microfinace.customer.entities.AddressType.values()[0], "Plot 5", "Mwanza", null, null, "TZ", null, null, true)) : List.of());
            return q;
        });
        return em;
    }
}
