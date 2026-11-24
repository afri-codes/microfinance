package tz.com.microfinace.cards.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cards.entities.Card;
import tz.com.microfinace.cards.entities.CardAuthorisation;
import tz.com.microfinace.cards.entities.CardProgram;
import tz.com.microfinace.cards.entities.CardSettlement;
import tz.com.microfinace.cards.repositories.*;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.compliance.entities.AmlOutcome;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.savings.dto.HoldResponse;
import tz.com.microfinace.savings.dto.SavingsAccountResponse;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.Channel;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CardsTest {
    private final UUID tenantId = UUID.randomUUID(), accountId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, Card> cards = new HashMap<>();
    private final Map<UUID, CardAuthorisation> auths = new LinkedHashMap<>();
    private final Map<UUID, CardSettlement> settlements = new HashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final SavingsService savings = mock(SavingsService.class);
    private final TransactionMonitor monitor = mock(TransactionMonitor.class);
    private final CardProgram program = new CardProgram();
    private BigDecimal available = new BigDecimal("500000");
    private Cards service;
    private Card card;

    @BeforeEach
    void setUp() {
        CardRepository cr = mock(CardRepository.class);
        stub(cr, cards);
        when(cr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(cards.get(i.getArgument(0))));
        when(cr.findByTenantIdAndProcessorToken(eq(tenantId), any())).thenAnswer(i -> cards.values().stream().filter(c -> c.getProcessorToken().equals(i.getArgument(1))).findFirst());
        CardAuthorisationRepository ar = mock(CardAuthorisationRepository.class);
        stub(ar, auths);
        when(ar.findByCardIdAndAuthId(any(), any())).thenAnswer(i -> auths.values().stream().filter(a -> a.getAuthId().equals(i.getArgument(1))).findFirst());
        when(ar.findByCardIdAndStatusInAndCreatedAtAfter(any(), any(), any())).thenAnswer(i -> auths.values().stream()
                .filter(a -> ((Collection<?>) i.getArgument(1)).contains(a.getStatus())).toList());
        when(ar.findByTenantIdAndStatusAndSettlementIdIsNull(eq(tenantId), any())).thenAnswer(i -> auths.values().stream()
                .filter(a -> a.getStatus() == i.getArgument(1) && a.getSettlementId() == null).toList());
        when(ar.findBySettlementId(any())).thenAnswer(i -> auths.values().stream().filter(a -> i.getArgument(0).equals(a.getSettlementId())).toList());
        CardSettlementRepository sr = mock(CardSettlementRepository.class);
        stub(sr, settlements);
        when(sr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(settlements.get(i.getArgument(0))));
        when(sr.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(i -> settlements.values().stream().filter(s -> s.getStatus() == i.getArgument(1)).toList());
        CardProgramRepository pr = mock(CardProgramRepository.class);
        when(pr.findByTenantId(tenantId)).thenReturn(Optional.of(program));
        SavingsDirectory directory = mock(SavingsDirectory.class);
        when(directory.balance(eq(tenantId), any())).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(new BigDecimal("500000"), "TZS")));
        when(savings.getAccount(eq(accountId), any())).thenAnswer(i -> { SavingsAccountResponse a = new SavingsAccountResponse(); a.setAvailableBalance(available); return a; });
        when(savings.placeHold(eq(accountId), any(), any())).thenAnswer(i -> {
            var h = (tz.com.microfinace.savings.dto.HoldRequest) i.getArgument(1);
            available = available.subtract(h.getAmount());
            HoldResponse hold = new HoldResponse();
            hold.setId(UUID.randomUUID());
            hold.setReferenceType(h.getReferenceType());
            hold.setReferenceId(h.getReferenceId());
            SavingsAccountResponse a = new SavingsAccountResponse();
            a.setHolds(List.of(hold));
            return a;
        });
        when(savings.withdraw(eq(accountId), any(), any(), any())).thenAnswer(i -> {
            TransactionResponse t = new TransactionResponse();
            t.setId(UUID.randomUUID());
            t.setStatus(TransactionStatus.POSTED);
            return t;
        });
        when(monitor.check(any())).thenReturn(new TransactionMonitor.Decision(AmlOutcome.ALLOW, null, 0, List.of()));
        PostingService posting = mock(PostingService.class);
        when(posting.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        LoanBook book = mock(LoanBook.class);
        when(book.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(new LoanBook.ChannelLeg("1130", null, null));
        FxRates fx = mock(FxRates.class);
        when(fx.costOf(any(), any(), any(), eq("USD"), eq("TZS"))).thenAnswer(i -> {
            BigDecimal amt = i.getArgument(2);
            return new FxRates.Conversion(amt, "USD", amt.multiply(new BigDecimal("2700")), "TZS", new BigDecimal("2700"), new BigDecimal("2650"), BigDecimal.ZERO);
        });
        service = new Cards(pr, cr, ar, sr, savings, directory, monitor, fx, posting, mock(GlAccountDirectory.class), book);

        program.setTenantId(tenantId);
        program.setHomeCountry("TZ");
        program.setPerTransactionLimit(new BigDecimal("1000000"));
        program.setDailyLimit(new BigDecimal("2000000"));
        program.setAtmDailyLimit(new BigDecimal("400000"));
        program.setProcessorName("Paycore");
        card = new Card();
        card.setTenantId(tenantId);
        card.setCustomerId(customerId);
        card.setAccountId(accountId);
        card.setCardNo("CRD-1");
        card.setProcessorToken("tok_7Hq2");
        card.setLast4("4242");
        card.setExpiryMonth(12);
        card.setExpiryYear(YearMonth.now().getYear() + 3);
        card.setDailyLimit(new BigDecimal("300000"));
        card.setAtmDailyLimit(new BigDecimal("200000"));
        cards.put(UUID.randomUUID(), card);
        card.setId(cards.keySet().iterator().next());
    }

    @Test
    void cardNumbersAreSpottedByLuhnAndTokensAreNot() {
        assertThat(Pan.containsPan("4111 1111 1111 1111")).isTrue();
        assertThat(Pan.containsPan("card 5500-0000-0000-0004 used")).isTrue();
        assertThat(Pan.containsPan("4111111111111112")).as("fails Luhn").isFalse();
        assertThat(Pan.containsPan("tok_7Hq2")).isFalse();
        assertThat(Pan.containsPan("{\"cardToken\":\"tok_9\",\"last4\":\"4242\",\"expiryMonth\":12}")).isFalse();
    }

    @Test
    void anAuthorisationHoldsTheAmountWithinTheCardsRulesAndClearingDebitsTheAccount() {
        assertThat(auth("A1", "60000", "TZS", CardAuthorisation.CardChannel.ECOM, "TZ").reason()).isEqualTo("CHANNEL_OFF");
        assertThat(auth("A2", "20", "USD", CardAuthorisation.CardChannel.POS, "KE").reason()).isEqualTo("ABROAD_OFF");
        Cards.AuthResponse ok = auth("A3", "150000", "TZS", CardAuthorisation.CardChannel.POS, "TZ");
        assertThat(ok.decision()).isEqualTo("APPROVED");
        assertThat(ok.authCode()).hasSize(6);
        assertThat(available).isEqualByComparingTo("350000");
        assertThat(auth("A3", "150000", "TZS", CardAuthorisation.CardChannel.POS, "TZ").authCode()).as("asked again, same answer").isEqualTo(ok.authCode());
        assertThat(auth("A4", "160000", "TZS", CardAuthorisation.CardChannel.POS, "TZ").reason()).isEqualTo("DAILY_LIMIT");
        card.setDailyLimit(new BigDecimal("2000000"));
        assertThat(auth("A5", "250000", "TZS", CardAuthorisation.CardChannel.ATM, "TZ").reason()).isEqualTo("ATM_DAILY_LIMIT");
        assertThat(auth("A6", "400000", "TZS", CardAuthorisation.CardChannel.POS, "TZ").reason()).isEqualTo("INSUFFICIENT_FUNDS");
        card.setAbroadEnabled(true);
        Cards.AuthResponse usd = auth("A7", "20", "USD", CardAuthorisation.CardChannel.POS, "KE");
        assertThat(usd.decision()).isEqualTo("APPROVED");
        assertThat(auths.values().stream().filter(a -> a.getAuthId().equals("A7")).findFirst().orElseThrow().getBilledAmount()).isEqualByComparingTo("54000");

        CardAuthorisation cleared = service.clear(program, new Cards.ClearingRequest("tok_7Hq2", "A3", new BigDecimal("140000")));
        assertThat(cleared.getStatus()).isEqualTo(CardAuthorisation.Status.CLEARED);
        verify(savings).releaseHold(eq(accountId), any(), contains("cleared"), any());
        verify(savings).withdraw(eq(accountId), argThat((TransactionRequest t) -> t.getChannel() == Channel.CARD && t.getAmount().compareTo(new BigDecimal("140000")) == 0),
                eq("CARD_CLEAR:" + cleared.getId()), any());
        assertThatThrownBy(() -> service.clear(program, new Cards.ClearingRequest("tok_7Hq2", "A7", new BigDecimal("25")))).hasMessageContaining("at most the authorised");
        assertThat(service.reverse(program, new Cards.ClearingRequest("tok_7Hq2", "A7", null)).getStatus()).isEqualTo(CardAuthorisation.Status.REVERSED);

        card.setStatus(Card.Status.LOST);
        assertThat(auth("A8", "1000", "TZS", CardAuthorisation.CardChannel.POS, "TZ").reason()).isEqualTo("LOST_CARD");
    }

    @Test
    void theCustomerBlocksAtOnceButCannotUndoABlockByStaffAndTheProcessorIsSettledByTwoPeople() {
        service.customerBlock(tenantId, customerId, card.getId(), true);
        assertThat(card.getStatus()).isEqualTo(Card.Status.BLOCKED);
        service.customerBlock(tenantId, customerId, card.getId(), false);
        assertThat(card.getStatus()).isEqualTo(Card.Status.ACTIVE);
        service.setStatus(card.getId(), Card.Status.BLOCKED, "Suspected fraud", ops);
        assertThatThrownBy(() -> service.customerBlock(tenantId, customerId, card.getId(), false)).hasMessageContaining("call the branch");
        service.setStatus(card.getId(), Card.Status.ACTIVE, null, ops);
        assertThatThrownBy(() -> service.controls(tenantId, customerId, card.getId(), new Cards.Controls(null, true, null, null, new BigDecimal("5000000"), null)))
                .hasMessageContaining("daily limit is 0 to 2000000");

        auth("B1", "100000", "TZS", CardAuthorisation.CardChannel.POS, "TZ");
        service.clear(program, new Cards.ClearingRequest("tok_7Hq2", "B1", null));
        assertThat(service.balancesByLedgerAccount(tenantId).get(LoanBook.CARD_SETTLEMENT + "|TZS")).isEqualByComparingTo("100000");
        CardSettlement s = service.prepareSettlement(ops);
        assertThat(s.getAmount()).isEqualByComparingTo("100000");
        assertThatThrownBy(() -> service.paySettlement(s.getId(), "TRF-1", ops)).hasMessage("You cannot approve a change you made");
        service.paySettlement(s.getId(), "TRF-1", manager);
        assertThat(postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly(LoanBook.CARD_SETTLEMENT, "1130"));
        assertThat(service.balancesByLedgerAccount(tenantId)).isEmpty();
    }

    @Test
    void refundsAndWonChargebacksReduceWhatTheProcessorIsPaid() {
        auth("C1", "100000", "TZS", CardAuthorisation.CardChannel.POS, "TZ");
        service.clear(program, new Cards.ClearingRequest("tok_7Hq2", "C1", null));
        tz.com.microfinace.cards.repositories.CardRefundRepository rr = mock(tz.com.microfinace.cards.repositories.CardRefundRepository.class);
        tz.com.microfinace.cards.entities.CardRefund refund = new tz.com.microfinace.cards.entities.CardRefund();
        refund.setAmount(new BigDecimal("15000"));
        refund.setCurrency("TZS");
        List<tz.com.microfinace.cards.entities.CardRefund> open = new ArrayList<>(List.of(refund));
        when(rr.findByTenantIdAndSettlementIdIsNull(tenantId)).thenAnswer(i -> open.stream().filter(f -> f.getSettlementId() == null).toList());
        when(rr.save(any())).thenAnswer(i -> i.getArgument(0));
        tz.com.microfinace.cards.repositories.CardDisputeRepository dr = mock(tz.com.microfinace.cards.repositories.CardDisputeRepository.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "refundRepository", rr);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "disputeRepository", dr);
        assertThat(service.balancesByLedgerAccount(tenantId).get(LoanBook.CARD_SETTLEMENT + "|TZS")).isEqualByComparingTo("85000");
        CardSettlement s = service.prepareSettlement(ops);
        assertThat(s.getAmount()).isEqualByComparingTo("85000");
        assertThat(refund.getSettlementId()).isEqualTo(s.getId());
    }

    private Cards.AuthResponse auth(String id, String amount, String currency, CardAuthorisation.CardChannel channel, String country) {
        return service.authorise(program, new Cards.AuthRequest("tok_7Hq2", id, new BigDecimal(amount), currency, "Shop", "5411", channel, country));
    }

    private static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(i -> { T e = i.getArgument(0); if (e.getId() == null) e.setId(UUID.randomUUID()); map.put(e.getId(), e); return e; });
        when(repo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(repo.findById(any())).thenAnswer(i -> Optional.ofNullable(map.get(i.getArgument(0))));
    }
}
