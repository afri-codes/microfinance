package tz.com.microfinace.cards.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cards.entities.*;
import tz.com.microfinace.cards.repositories.*;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CardOperationsTest {
    private final UUID tenantId = UUID.randomUUID(), accountId = UUID.randomUUID();
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, Card> cards = new HashMap<>();
    private final Map<UUID, CardAuthorisation> auths = new LinkedHashMap<>();
    private final Map<UUID, CardFee> fees = new LinkedHashMap<>();
    private final Map<UUID, CardRefund> refunds = new LinkedHashMap<>();
    private final Map<UUID, CardDispute> disputes = new LinkedHashMap<>();
    private final List<SavingsDirectory.Adjustment> adjustments = new ArrayList<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final CardProgram program = new CardProgram();
    private final SavingsDirectory savings = mock(SavingsDirectory.class);
    private BigDecimal available = new BigDecimal("100000");
    private CardOperations operations;
    private Card card;

    @BeforeEach
    void setUp() {
        CardRepository cr = mock(CardRepository.class);
        stub(cr, cards);
        when(cr.findByTenantIdAndProcessorToken(eq(tenantId), any())).thenAnswer(i -> cards.values().stream().filter(c -> c.getProcessorToken().equals(i.getArgument(1))).findFirst());
        when(cr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(cards.get(i.getArgument(0))));
        CardAuthorisationRepository ar = mock(CardAuthorisationRepository.class);
        stub(ar, auths);
        when(ar.findByCardIdAndAuthId(any(), any())).thenAnswer(i -> auths.values().stream().filter(a -> a.getAuthId().equals(i.getArgument(1))).findFirst());
        CardFeeRepository fr = mock(CardFeeRepository.class);
        stub(fr, fees);
        when(fr.findByTenantIdAndReference(eq(tenantId), any())).thenAnswer(i -> fees.values().stream().filter(f -> f.getReference().equals(i.getArgument(1))).findFirst());
        when(fr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(fees.get(i.getArgument(0))));
        when(fr.findByStatus(any())).thenAnswer(i -> fees.values().stream().filter(f -> f.getStatus() == i.getArgument(0)).toList());
        CardRefundRepository rr = mock(CardRefundRepository.class);
        stub(rr, refunds);
        when(rr.findByCardIdAndRefundId(any(), any())).thenAnswer(i -> refunds.values().stream().filter(f -> f.getRefundId().equals(i.getArgument(1))).findFirst());
        CardDisputeRepository dr = mock(CardDisputeRepository.class);
        stub(dr, disputes);
        when(dr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(disputes.get(i.getArgument(0))));
        when(dr.existsByAuthorisationIdAndStatus(any(), any())).thenAnswer(i -> disputes.values().stream()
                .anyMatch(d -> d.getAuthorisationId().equals(i.getArgument(0)) && d.getStatus() == i.getArgument(1)));
        when(dr.findByTenantIdAndDisputeNo(eq(tenantId), any())).thenAnswer(i -> disputes.values().stream().filter(d -> d.getDisputeNo().equals(i.getArgument(1))).findFirst());
        when(dr.findByTenantIdAndStatusIn(eq(tenantId), any())).thenAnswer(i -> disputes.values().stream().filter(d -> ((Collection<?>) i.getArgument(1)).contains(d.getStatus())).toList());
        CardProgramRepository pr = mock(CardProgramRepository.class);
        when(pr.findByTenantId(tenantId)).thenReturn(Optional.of(program));
        when(savings.balance(eq(tenantId), any())).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(new BigDecimal("100000"), "TZS")));
        when(savings.available(eq(tenantId), eq(accountId))).thenAnswer(i -> available);
        when(savings.adjust(eq(tenantId), any(), any())).thenAnswer(i -> {
            SavingsDirectory.Adjustment a = i.getArgument(1);
            available = a.credit() ? available.add(a.amount()) : available.subtract(a.amount());
            adjustments.add(a);
            return UUID.randomUUID();
        });
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        operations = new CardOperations(pr, cr, ar, fr, rr, dr, savings, posting, mock(GlAccountDirectory.class));

        program.setTenantId(tenantId);
        program.setProcessorUrl("http://localhost:1");
        program.setIssuanceFee(new BigDecimal("5000"));
        program.setAtmWithdrawalFee(new BigDecimal("1500"));
        program.setForeignFeePercent(new BigDecimal("2.5"));
        card = new Card();
        card.setTenantId(tenantId);
        card.setAccountId(accountId);
        card.setCardNo("CRD-1");
        card.setProcessorToken("tok_1");
        card.setLast4("4242");
        card.setExpiryMonth(12);
        card.setExpiryYear(YearMonth.now().getYear() + 2);
        card = cr.save(card);
    }

    private CardAuthorisation cleared(String authId, String amount, String currency, CardAuthorisation.CardChannel channel) {
        CardAuthorisation a = new CardAuthorisation();
        a.setTenantId(tenantId);
        a.setCardId(card.getId());
        a.setAuthId(authId);
        a.setAmount(new BigDecimal(amount));
        a.setBilledAmount(new BigDecimal(amount));
        a.setClearedAmount(new BigDecimal(amount));
        a.setCurrency(currency);
        a.setChannel(channel);
        a.setStatus(CardAuthorisation.Status.CLEARED);
        a.setClearedAt(LocalDateTime.now().minusDays(3));
        auths.put(UUID.randomUUID(), a);
        a.setId(auths.keySet().stream().reduce((x, y) -> y).orElseThrow());
        return a;
    }

    @Test
    void feesAreChargedOnceTriedAgainWhenUnpaidAndWaivedByASecondPerson() {
        CardFee issuance = operations.charge(card, CardFee.Type.ISSUANCE, program.getIssuanceFee(), "ISSUANCE:" + card.getId()).orElseThrow();
        assertThat(issuance.getStatus()).isEqualTo(CardFee.Status.CHARGED);
        assertThat(operations.charge(card, CardFee.Type.ISSUANCE, program.getIssuanceFee(), "ISSUANCE:" + card.getId()).orElseThrow().getId()).isEqualTo(issuance.getId());
        assertThat(adjustments).singleElement().satisfies(a -> {
            assertThat(a.credit()).isFalse();
            assertThat(a.counterAccountCode()).isEqualTo("4260");
        });

        operations.afterClearing(program, card, cleared("ATM1", "50000", "TZS", CardAuthorisation.CardChannel.ATM));
        operations.afterClearing(program, card, cleared("FX1", "40000", "USD", CardAuthorisation.CardChannel.ECOM));
        assertThat(fees.values()).extracting(CardFee::getType).containsExactly(CardFee.Type.ISSUANCE, CardFee.Type.ATM_WITHDRAWAL, CardFee.Type.FOREIGN_TRANSACTION);
        assertThat(fees.values().stream().filter(f -> f.getType() == CardFee.Type.FOREIGN_TRANSACTION).findFirst().orElseThrow().getAmount()).isEqualByComparingTo("1000");

        available = BigDecimal.ZERO;
        CardFee unpaid = operations.charge(card, CardFee.Type.ANNUAL, new BigDecimal("12000"), "ANNUAL:x").orElseThrow();
        assertThat(unpaid.getStatus()).isEqualTo(CardFee.Status.UNPAID);
        available = new BigDecimal("20000");
        operations.dailyFees();
        assertThat(unpaid.getStatus()).isEqualTo(CardFee.Status.CHARGED);

        operations.requestWaiver(issuance.getId(), "Card replaced after the bank's error", ops);
        assertThatThrownBy(() -> operations.approveWaiver(issuance.getId(), ops)).hasMessageContaining("cannot approve a change you made");
        operations.approveWaiver(issuance.getId(), manager);
        assertThat(issuance.getStatus()).isEqualTo(CardFee.Status.WAIVED);
        assertThat(adjustments.get(adjustments.size() - 1).credit()).as("refunded").isTrue();
    }

    @Test
    void aRefundCreditsTheCustomerAgainstWhatTheProcessorIsOwedOnce() {
        cleared("P1", "30000", "TZS", CardAuthorisation.CardChannel.POS);
        CardRefund r = operations.refund(program, new CardOperations.RefundRequest("tok_1", "RF-1", "P1", new BigDecimal("10000"), "TZS", "Duka"));
        assertThat(operations.refund(program, new CardOperations.RefundRequest("tok_1", "RF-1", "P1", new BigDecimal("10000"), "TZS", "Duka")).getId()).isEqualTo(r.getId());
        assertThat(adjustments).singleElement().satisfies(a -> {
            assertThat(a.credit()).isTrue();
            assertThat(a.counterAccountCode()).isEqualTo(LoanBook.CARD_SETTLEMENT);
        });
        assertThatThrownBy(() -> operations.refund(program, new CardOperations.RefundRequest("tok_1", "RF-2", "P1", new BigDecimal("30001"), "TZS", null)))
                .hasMessageContaining("at most the cleared");
    }

    @Test
    void aLostDisputeTakesBackTheProvisionalCreditAndWritesOffWhatTheAccountCannotRepay() {
        CardAuthorisation a = cleared("P2", "80000", "TZS", CardAuthorisation.CardChannel.ECOM);
        CardDispute d = operations.open(new CardOperations.DisputeRequest(a.getId(), CardDispute.Reason.NOT_RECEIVED, null, "Goods never arrived", null), ops);
        assertThat(d.getAmount()).isEqualByComparingTo("80000");
        assertThatThrownBy(() -> operations.open(new CardOperations.DisputeRequest(a.getId(), CardDispute.Reason.DUPLICATE, null, "again", null), ops)).hasMessageContaining("already disputed");
        assertThatThrownBy(() -> operations.provisionalCredit(d.getId(), ops)).hasMessageContaining("cannot approve a change you made");
        operations.provisionalCredit(d.getId(), manager);
        assertThat(operations.balancesByLedgerAccount(tenantId)).containsEntry("1395|TZS", new BigDecimal("80000"));

        available = new BigDecimal("50000"); // the customer spent part of it
        operations.staffOutcome(d.getId(), false, "Processor letter PL-77: merchant proved delivery", manager);
        assertThat(d.getStatus()).isEqualTo(CardDispute.Status.LOST);
        assertThat(adjustments.get(adjustments.size() - 1).amount()).isEqualByComparingTo("50000");
        assertThat(d.getWrittenOff()).isEqualByComparingTo("30000");
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("5480", "1395"));
        assertThat(operations.balancesByLedgerAccount(tenantId)).isEmpty();
    }

    @Test
    void aWonDisputeWithACreditSettlesTheReceivableAgainstTheProcessorAndOldPaymentsAreRefused() {
        CardAuthorisation a = cleared("P3", "20000", "TZS", CardAuthorisation.CardChannel.POS);
        CardDispute d = operations.open(new CardOperations.DisputeRequest(a.getId(), CardDispute.Reason.DUPLICATE, null, "Charged twice", null), ops);
        operations.provisionalCredit(d.getId(), manager);
        program.setTenantId(tenantId);
        operations.processorOutcome(program, new CardOperations.Outcome(d.getDisputeNo(), true, "CB granted"));
        assertThat(d.getStatus()).isEqualTo(CardDispute.Status.WON);
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.CARD_SETTLEMENT, "1395"));
        assertThat(operations.processorOutcome(program, new CardOperations.Outcome(d.getDisputeNo(), false, null)).getStatus()).as("decided once").isEqualTo(CardDispute.Status.WON);

        CardAuthorisation old = cleared("P4", "5000", "TZS", CardAuthorisation.CardChannel.POS);
        old.setClearedAt(LocalDateTime.now().minusDays(121));
        assertThatThrownBy(() -> operations.open(new CardOperations.DisputeRequest(old.getId(), CardDispute.Reason.CANCELLED, null, "late", null), ops))
                .hasMessageContaining("120-day dispute window");
    }

    private static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(i -> { T e = i.getArgument(0); if (e.getId() == null) e.setId(UUID.randomUUID()); map.put(e.getId(), e); return e; });
        when(repo.findById(any())).thenAnswer(i -> Optional.ofNullable(map.get(i.getArgument(0))));
    }
}
