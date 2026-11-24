package tz.com.microfinace.payment.services;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.payment.entities.InboundCredit;
import tz.com.microfinace.payment.entities.PaymentOrder;
import tz.com.microfinace.payment.entities.RailSettings;
import tz.com.microfinace.payment.repositories.InboundCreditRepository;
import tz.com.microfinace.payment.repositories.PaymentOrderRepository;
import tz.com.microfinace.payment.repositories.RailSettingsRepository;
import tz.com.microfinace.payments.entities.TargetType;
import tz.com.microfinace.payments.services.PaymentRouter;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentRailTest {
    final UUID tenantId = UUID.randomUUID(), branch = UUID.randomUUID(), applicationId = UUID.randomUUID(), customer = UUID.randomUUID(), loanId = UUID.randomUUID();
    final AuthContext officer = ctx(), checker = ctx();
    final Map<UUID, PaymentOrder> orders = new LinkedHashMap<>();
    final Map<UUID, InboundCredit> credits = new LinkedHashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    final Map<String, String> names = new HashMap<>();
    String answer = "ACSC", reason = null;
    final List<String> sent = new ArrayList<>();

    final RailSettingsRepository settingsRepo = mock(RailSettingsRepository.class);
    final PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
    final InboundCreditRepository creditRepo = mock(InboundCreditRepository.class);
    final IntegrationSecrets secrets = mock(IntegrationSecrets.class);
    final LoanApplicationService applications = mock(LoanApplicationService.class);
    final CustomerService customers = mock(CustomerService.class);
    final LoanBook loanBook = mock(LoanBook.class);
    final PostingService postingService = mock(PostingService.class);
    final PaymentRail rail = new PaymentRail() {
        public Optional<String> payeeName(RailSettings r, String account, String agent) {
            return Optional.ofNullable(names.get(account));
        }

        public String send(RailSettings r, String pacs008, String signature) {
            assertThat(signature).isEqualTo(RailSigner.hmac("s3cret", pacs008));
            sent.add(pacs008);
            String e2e = pacs008.replaceAll("(?s).*<EndToEndId>([^<]+)</EndToEndId>.*", "$1");
            return "<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:pacs.002.001.10\"><FIToFIPmtStsRpt><TxInfAndSts><OrgnlEndToEndId>" + e2e
                    + "</OrgnlEndToEndId><TxSts>" + answer + "</TxSts>" + (reason == null ? "" : "<StsRsnInf><Rsn><Cd>" + reason + "</Cd></Rsn><AddtlInf>Account closed</AddtlInf></StsRsnInf>")
                    + "</TxInfAndSts></FIToFIPmtStsRpt></Document>";
        }
    };
    final PayoutService payouts = new PayoutService(settingsRepo, orderRepo, rail, new RailSigner(secrets), secrets, applications, customers, loanBook, postingService,
            mock(GlAccountDirectory.class), mock(PlatformTransactionManager.class));

    PaymentRailTest() {
        RailSettings s = new RailSettings();
        s.setTenantId(tenantId);
        s.setScheme("TIPS");
        s.setEndpointUrl("https://tips.example");
        s.setOurBic("UPNDTZTZ");
        s.setOurAccount("0150123456700");
        s.setOurName("Upendo SACCOS Ltd");
        s.setOurTown("Dar es Salaam");
        s.setOurCountry("TZ");
        when(settingsRepo.findByTenantId(tenantId)).thenReturn(Optional.of(s));
        when(secrets.read(eq(tenantId), eq("payment-rail"), any())).thenReturn(Map.of("sharedSecret", "s3cret"));
        stub(orderRepo, orders);
        when(orderRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(orders.get(i.getArgument(0))));
        when(orderRepo.findByTenantIdAndOrderNo(eq(tenantId), any())).thenAnswer(i -> orders.values().stream().filter(o -> o.getOrderNo().equals(i.getArgument(1))).findFirst());
        when(orderRepo.findByTenantIdAndEndToEndId(eq(tenantId), any())).thenAnswer(i -> orders.values().stream().filter(o -> i.getArgument(1).equals(o.getEndToEndId())).findFirst());
        when(orderRepo.findByTenantIdAndStatusInOrderByCreatedAt(eq(tenantId), any())).thenAnswer(i -> orders.values().stream()
                .filter(o -> ((Collection<?>) i.getArgument(1)).contains(o.getStatus())).toList());
        stub(creditRepo, credits);
        ApplicationResponse a = new ApplicationResponse();
        a.setId(applicationId);
        a.setCustomerId(customer);
        a.setBranchId(branch);
        a.setCurrency("TZS");
        a.setStatus(ApplicationStatus.ACCEPTED);
        when(applications.get(eq(applicationId), any())).thenReturn(a);
        when(customers.getContact(tenantId, customer)).thenReturn(new CustomerContactView(customer, "CU-1", "Asha Mwanaisha Juma", "Asha", "+255754000111", null, "en", CustomerStatus.ACTIVE));
        when(loanBook.channel(any(), any(), eq(Channel.BANK), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", branch, null));
        when(postingService.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
    }

    @Test
    void namesAreComparedAsWordsIgnoringCaseAccentsTitlesAndOrder() {
        assertThat(NameMatcher.score("Asha Juma", "MRS ASHA JUMA")).isEqualByComparingTo("1");
        assertThat(NameMatcher.score("Asha Juma", "Juma, Asha")).isEqualByComparingTo("1");
        assertThat(NameMatcher.score("Asha Mwanaisha Juma", "ASHA JUMA")).as("middle name left out").isEqualByComparingTo("0.95");
        assertThat(NameMatcher.score("José Mrema", "JOSE MREMA")).isEqualByComparingTo("1");
        assertThat(NameMatcher.score("Asha Juma", "Asha Jumah")).as("spelt differently: a close match at most").isBetween(new BigDecimal("0.80"), new BigDecimal("0.90"));
        assertThat(NameMatcher.score("Asha Juma", "Peter Mrema")).isLessThan(new BigDecimal("0.80"));
    }

    @Test
    void iso20022MessagesAreBuiltEscapedAndReadSafely() {
        String x = Iso20022.pacs008(new Iso20022.CreditTransfer("MSG1", "E2E1", UUID.randomUUID().toString(), new BigDecimal("1500000"), "TZS", LocalDate.of(2026, 11, 15),
                new Iso20022.Party("Upendo SACCOS Ltd", "0150123456700", "UPNDTZTZ", "Dar es Salaam", "TZ"),
                new Iso20022.Party("Asha & Juma <Duka>", "0200987654321", "NMIBTZTZ", "Moshi", "TZ"), "LN-1"));
        assertThat(x).contains("urn:iso:std:iso:20022:tech:xsd:pacs.008.001.08").contains("<IntrBkSttlmAmt Ccy=\"TZS\">1500000.00</IntrBkSttlmAmt>")
                .contains("<Nm>Asha &amp; Juma &lt;Duka&gt;</Nm>").contains("<PstlAdr><TwnNm>Moshi</TwnNm><Ctry>TZ</Ctry></PstlAdr>").contains("<BICFI>NMIBTZTZ</BICFI>");
        assertThat(Iso20022.inboundPacs008(x)).singleElement().satisfies(t -> {
            assertThat(t.endToEndId()).isEqualTo("E2E1");
            assertThat(t.creditor().name()).isEqualTo("Asha & Juma <Duka>");
            assertThat(t.creditor().account()).isEqualTo("0200987654321");
            assertThat(t.remittance()).isEqualTo("LN-1");
        });
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><Document><TxSts>&e;</TxSts></Document>";
        assertThatThrownBy(() -> Iso20022.pacs002(xxe)).isInstanceOf(IllegalArgumentException.class);
        String camt = "<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.054.001.08\"><BkToCstmrDbtCdtNtfctn><Ntfctn><Ntry><Amt Ccy=\"TZS\">50000.00</Amt><CdtDbtInd>CRDT</CdtDbtInd>"
                + "<BookgDt><Dt>2026-11-15</Dt></BookgDt><NtryDtls><TxDtls><Refs><EndToEndId>IN-7</EndToEndId></Refs><RltdPties><Dbtr><Nm>Asha Juma</Nm></Dbtr>"
                + "<DbtrAcct><Id><Othr><Id>0200</Id></Othr></Id></DbtrAcct></RltdPties><RmtInf><Ustrd>LN-1</Ustrd></RmtInf></TxDtls></NtryDtls></Ntry></Ntfctn></BkToCstmrDbtCdtNtfctn></Document>";
        assertThat(Iso20022.camtEntries(camt)).singleElement().satisfies(e -> {
            assertThat(e.credit()).isTrue();
            assertThat(e.endToEndId()).isEqualTo("IN-7");
            assertThat(e.counterpartyName()).isEqualTo("Asha Juma");
            assertThat(e.counterpartyAccount()).isEqualTo("0200");
            assertThat(e.bookingDate()).isEqualTo(LocalDate.of(2026, 11, 15));
        });
    }

    @Test
    void aPayoutIsCheckedHeldOrBlockedThenSentSettledOrRejected() {
        names.put("0200987654321", "ASHA JUMA");      // middle name missing: MATCH
        names.put("0200111111111", "ASHA JUMAH");     // CLOSE_MATCH
        names.put("0200222222222", "PETER MREMA");    // NO_MATCH
        PaymentOrder ok = payouts.create(new PayoutService.PayeeRequest(applicationId, "0200 9876 54321", "NMIBTZTZ", "Moshi", "TZ"), officer);
        assertThat(ok.getMatchResult()).isEqualTo(PaymentOrder.Match.MATCH);
        assertThat(ok.getStatus()).isEqualTo(PaymentOrder.Status.READY);

        PaymentOrder close = payouts.create(new PayoutService.PayeeRequest(applicationId, "0200111111111", "NMIBTZTZ", null, null), officer);
        assertThat(close.getStatus()).isEqualTo(PaymentOrder.Status.HELD_FOR_CONFIRMATION);
        assertThatThrownBy(() -> payouts.requireReady(tenantId, close.getOrderNo(), applicationId)).hasMessageContaining("HELD_FOR_CONFIRMATION");
        payouts.requestOverride(close.getId(), "Customer showed the bank card at the branch; the bank spells it JUMAH", officer);
        assertThatThrownBy(() -> payouts.approveOverride(close.getId(), officer)).hasMessage("You cannot approve a change you made");
        assertThat(payouts.approveOverride(close.getId(), checker).getStatus()).isEqualTo(PaymentOrder.Status.READY);

        PaymentOrder none = payouts.create(new PayoutService.PayeeRequest(applicationId, "0200222222222", "NMIBTZTZ", null, null), officer);
        assertThat(none.getStatus()).isEqualTo(PaymentOrder.Status.PAYEE_MISMATCH);
        assertThatThrownBy(() -> payouts.requestOverride(none.getId(), "x", officer)).hasMessageContaining("cannot be overridden");

        payouts.requireReady(tenantId, ok.getOrderNo(), applicationId);
        payouts.release(tenantId, ok.getOrderNo(), loanId, "LN-1", new BigDecimal("976400"), "TZS", branch, checker.userId());
        assertThat(ok.getStatus()).isEqualTo(PaymentOrder.Status.SETTLED);
        assertThat(sent).singleElement().asString().contains("<Nm>ASHA JUMA</Nm>").contains("<Ustrd>LN-1</Ustrd>");
        assertThat(postings).singleElement().satisfies(j -> assertThat(j.lines()).extracting(PostingService.Line::accountCode).containsExactly("2495", "1130"));

        answer = "RJCT";
        reason = "AC04";
        payouts.release(tenantId, close.getOrderNo(), loanId, "LN-2", new BigDecimal("500000"), "TZS", branch, checker.userId());
        assertThat(close.getStatus()).isEqualTo(PaymentOrder.Status.REJECTED);
        assertThat(close.getStatusReason()).isEqualTo("AC04");
        assertThat(payouts.inClearing(tenantId)).containsEntry("2495|TZS", new BigDecimal("500000"));
        assertThatThrownBy(() -> payouts.resend(close.getId(), officer)).hasMessageContaining("correct the payee first");
        payouts.correct(close.getId(), new PayoutService.PayeeRequest(null, "0200987654321", "NMIBTZTZ", null, null), officer);
        answer = "ACSC";
        reason = null;
        assertThat(payouts.resend(close.getId(), officer).getStatus()).isEqualTo(PaymentOrder.Status.SETTLED);
        assertThat(payouts.inClearing(tenantId)).containsEntry("2495|TZS", BigDecimal.ZERO);
    }

    @Test
    void creditsAreRoutedByTheirReferenceOnceAndTheRestHeldInSuspense() {
        PaymentRouter router = mock(PaymentRouter.class);
        LoanService loans = mock(LoanService.class);
        when(router.resolve(tenantId, "LN-1")).thenReturn(Optional.of(new PaymentRouter.Target(TargetType.LOAN, loanId)));
        when(router.resolve(tenantId, "WHO?")).thenReturn(Optional.empty());
        LoanTransactionResponse r = new LoanTransactionResponse();
        r.setId(UUID.randomUUID());
        when(loans.repay(eq(loanId), any(), any(), any())).thenReturn(r);
        when(loanBook.channel(any(), any(), eq(Channel.BANK), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", null, null));
        when(creditRepo.findByTenantIdAndEndToEndId(eq(tenantId), any())).thenAnswer(i -> credits.values().stream().filter(c -> c.getEndToEndId().equals(i.getArgument(1))).findFirst());
        InboundService inbound = new InboundService(creditRepo, orderRepo, router, loans, mock(SavingsService.class), payouts, loanBook, mock(PlatformTransactionManager.class));
        String xml = Iso20022.pacs008(new Iso20022.CreditTransfer("M", "IN-1", null, new BigDecimal("45000"), "TZS", LocalDate.now(),
                new Iso20022.Party("Asha Juma", "0200", "NMIBTZTZ", null, null), new Iso20022.Party("Upendo", "0150", "UPNDTZTZ", null, null), "LN-1"));
        assertThat(inbound.credits(tenantId, xml)).singleElement().satisfies(c -> assertThat(c.getStatus()).isEqualTo(InboundCredit.Status.APPLIED));
        inbound.credits(tenantId, xml);
        verify(loans, times(1)).repay(eq(loanId), argThat((RepaymentRequest q) -> q.getChannel() == Channel.BANK && q.getExternalRef().equals("IN-1")), eq("RAIL:IN-1"), any());
        String unknown = xml.replace("IN-1", "IN-2").replace("LN-1", "WHO?");
        assertThat(inbound.credits(tenantId, unknown)).singleElement().satisfies(c -> {
            assertThat(c.getStatus()).isEqualTo(InboundCredit.Status.SUSPENSE);
            assertThat(c.getNote()).contains("WHO?");
        });
        verify(router).suspense(eq(tenantId), argThat(a -> a.compareTo(new BigDecimal("45000")) == 0), eq("TZS"), eq("1130"), eq("2410"), eq(true), eq("RAIL_SUSPENSE:IN-2"), any(), any());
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
