package tz.com.microfinace.savings.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.savings.dto.*;
import tz.com.microfinace.savings.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SavingsServicesTest {
    private final SavingsFixture f = new SavingsFixture();

    @Test
    void opensForEligibleActiveCustomersOnly() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms("10000", "5000", "6"));
        v.setEligibleSegments(Set.of(CustomerSegment.WOMEN, CustomerSegment.YOUTH));
        v.setMinKycTier(KycTier.ENHANCED);

        assertThatThrownBy(() -> open(v)).hasMessageContaining("only for the").hasMessageContaining("with ENHANCED KYC (customer has STANDARD)");
        f.customer = f.customer(CustomerStatus.PENDING_KYC, CustomerSegment.WOMEN);
        assertThatThrownBy(() -> open(v)).hasMessageContaining("PENDING_KYC");

        f.customer = f.customer(CustomerStatus.ACTIVE, CustomerSegment.WOMEN);
        v.setMinKycTier(KycTier.STANDARD);
        SavingsAccountResponse opened = open(v);
        assertThat(opened.getStatus()).isEqualTo(SavingsAccountStatus.PENDING_FUNDING);
        assertThat(opened.getMandate()).isEqualTo(Mandate.SINGLE);
        assertThatThrownBy(() -> open(v)).hasMessageContaining("already has an open");
    }

    @Test
    void theFirstDepositMeetsTheMinimumAfterTheOpeningFeeAndActivatesTheAccount() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms("10000", null, "6"),
                SavingsFixture.fee(FeeType.ACCOUNT_OPENING, FeeBasis.FLAT, "2000", "18"));
        UUID id = open(v).getId();

        assertThatThrownBy(() -> deposit(id, "11000", "k1")).hasMessageContaining("at least 10000 after the opening fee of 2360");
        TransactionResponse dep = deposit(id, "50000", "k2");

        assertThat(dep.getCharges()).singleElement().satisfies(c -> assertThat(c.getAmount()).isEqualByComparingTo("2360"));
        SavingsAccount a = f.accounts.get(id);
        assertThat(a.getStatus()).isEqualTo(SavingsAccountStatus.ACTIVE);
        assertThat(a.getLedgerBalance()).isEqualByComparingTo("47640");
        assertThat(f.postings).singleElement().satisfies(p -> {
            assertThat(p.lines()).anySatisfy(l -> assertThat(l.accountCode()).isEqualTo("1120"));
            assertThat(p.lines()).anySatisfy(l -> assertThat(l.accountCode()).isEqualTo("2320"));
        });
        assertThat(f.allPostingsBalance()).isTrue();
    }

    @Test
    void aRetriedDepositIsPostedOnce() {
        UUID id = funded("100000");
        int before = f.postings.size();

        TransactionResponse first = deposit(id, "5000", "mpesa-1");
        TransactionResponse again = deposit(id, "5000", "mpesa-1");

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(f.postings).hasSize(before + 1);
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("105000");
    }

    @Test
    void withdrawalsRespectMinimumBalanceHoldsAndFreezes() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, "5000", "6"),
                SavingsFixture.fee(FeeType.WITHDRAWAL, FeeBasis.FLAT, "500", null));
        UUID id = open(v).getId();
        deposit(id, "100000", "d1");
        f.service.placeHold(id, new HoldRequest(HoldType.HOLD, new BigDecimal("30000"), "Court order 12/2026", "COURT_ORDER", "12/2026", null), f.manager);

        assertThat(f.service.getAccount(id, f.teller).getAvailableBalance()).isEqualByComparingTo("65000");
        assertThatThrownBy(() -> withdraw(id, "64600", "w1")).hasMessageContaining("65000.00 available, 65100.00 needed including fees");
        TransactionResponse w = withdraw(id, "60000", "w2");
        assertThat(w.getCharges()).singleElement().satisfies(c -> assertThat(c.getAmount()).isEqualByComparingTo("500"));
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("39500");

        f.service.placeHold(id, new HoldRequest(HoldType.FREEZE, null, "AML investigation", "AML_CASE", "C-9", null), f.manager);
        assertThatThrownBy(() -> withdraw(id, "100", "w3")).hasMessageContaining("frozen");
        assertThat(f.allPostingsBalance()).isTrue();
    }

    @Test
    void theWithdrawalFeeIsChargedOnTheCounterChannelsUnlessTheProductNamesOthers() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "6"), SavingsFixture.fee(FeeType.WITHDRAWAL, FeeBasis.FLAT, "500", null));
        UUID id = open(v).getId();
        deposit(id, "100000", "d1");
        assertThat(withdraw(id, "10000", "teller").getCharges()).singleElement().satisfies(c -> assertThat(c.getAmount()).isEqualByComparingTo("500"));
        TransactionResponse card = f.service.withdraw(id, new TransactionRequest(new BigDecimal("48500"), Channel.CARD, "AU-1", "Card 4821 Shoprite", null, null, null, null), "card-1", f.teller);
        assertThat(card.getCharges()).as("a card payment carries its own pricing").isEmpty();
        TransactionResponse sent = f.service.withdraw(id, new TransactionRequest(new BigDecimal("20000"), Channel.REMITTANCE, "RMO-1", "Remittance", null, null, null, null), "rmo-1", f.teller);
        assertThat(sent.getCharges()).isEmpty();
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("21000"); // 100,000 - 10,500 - 48,500 - 20,000

        ProductFee onCards = SavingsFixture.fee(FeeType.WITHDRAWAL, FeeBasis.FLAT, "300", null);
        onCards.setChannels("CASH CARD");
        UUID other = open(f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "6"), onCards)).getId();
        deposit(other, "50000", "d2");
        assertThat(f.service.withdraw(other, new TransactionRequest(new BigDecimal("1000"), Channel.CARD, "AU-2", "Card", null, null, null, null), "card-2", f.teller).getCharges())
                .as("this product charges card payments").singleElement().satisfies(c -> assertThat(c.getAmount()).isEqualByComparingTo("300"));
        assertThat(f.service.withdraw(other, new TransactionRequest(new BigDecimal("1000"), Channel.BANK, "TRF-9", "Bank", null, null, null, null), "bank-2", f.teller).getCharges())
                .as("but not bank withdrawals").isEmpty();
        assertThat(f.allPostingsBalance()).isTrue();
    }

    @Test
    void holdsAreReleasedBySomeoneElse() {
        UUID id = funded("100000");
        SavingsAccountResponse held = f.service.placeHold(id, new HoldRequest(HoldType.LIEN, new BigDecimal("20000"), "Cash collateral", "LOAN", "LN-1", null), f.teller);
        UUID holdId = held.getHolds().get(0).getId();

        assertThatThrownBy(() -> f.service.releaseHold(id, holdId, "Loan repaid", f.teller)).hasMessageContaining("someone other than");
        assertThat(f.service.releaseHold(id, holdId, "Loan repaid", f.manager).getHeldAmount()).isEqualByComparingTo("0");
    }

    @Test
    void largeWithdrawalsWaitForADifferentUserAndThePendingRowIsPosted() {
        f.settings = new SavingsSettings(f.tenantId, "1120", "1140", "1130", new BigDecimal("50000"), null);
        UUID id = funded("200000");

        TransactionResponse pending = withdraw(id, "80000", "big-1");
        assertThat(pending.getStatus()).isEqualTo(TransactionStatus.PENDING_APPROVAL);
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("200000");
        assertThat(f.service.getAccount(id, f.teller).getAvailableBalance()).isEqualByComparingTo("120000"); // reserved

        assertThatThrownBy(() -> f.service.approveWithdrawal(pending.getId(), null, f.teller)).hasMessage("You cannot approve a change you made");
        TransactionResponse posted = f.service.approveWithdrawal(pending.getId(), "ID checked", f.manager);

        assertThat(posted.getId()).isEqualTo(pending.getId());
        assertThat(posted.getStatus()).isEqualTo(TransactionStatus.POSTED);
        assertThat(posted.getApprovedBy()).isEqualTo(f.manager.userId());
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("120000");
    }

    @Test
    void aReversalRestoresTheBalanceAndIsDoneBySomeoneElse() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "6"),
                SavingsFixture.fee(FeeType.WITHDRAWAL, FeeBasis.PERCENT, "1", null));
        UUID id = open(v).getId();
        deposit(id, "100000", "d1");
        TransactionResponse w = withdraw(id, "40000", "w1");
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("59600");

        assertThatThrownBy(() -> f.service.reverseTransaction(w.getId(), "Wrong account", f.teller)).hasMessageContaining("someone other than");
        TransactionResponse reversal = f.service.reverseTransaction(w.getId(), "Wrong account", f.manager);

        assertThat(reversal.getType()).isEqualTo(TransactionType.REVERSAL);
        assertThat(reversal.getCharges()).hasSize(1); // the fee comes back too
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("100000");
        assertThat(f.transactions.get(w.getId()).getStatus()).isEqualTo(TransactionStatus.REVERSED);
        verify(f.postingService).reverse(eq(f.tenantId), any(), eq("SAVINGS_REVERSAL:" + w.getId()), any(), any(), eq(f.manager.userId()));
    }

    @Test
    void aFixedDepositIsLockedUntilMaturityAndCanBeBrokenWithAPenalty() {
        SavingsTerms t = SavingsFixture.terms("100000", null, "9");
        t.setMinTermMonths(6);
        t.setMaxTermMonths(24);
        t.setInterestPostingFrequency(InterestPostingFrequency.AT_MATURITY);
        t.setEarlyWithdrawalPenaltyRate(new BigDecimal("2"));
        VersionResponse v = f.product(ProductCategory.FIXED_DEPOSIT, t);
        assertThatThrownBy(() -> f.service.openAccount(new OpenAccountRequest(f.customerId, v.getProductId(), null, 3, null, null, null, null, null), f.teller))
                .hasMessageContaining("6 to 24 months");
        UUID id = f.service.openAccount(new OpenAccountRequest(f.customerId, v.getProductId(), null, 12, MaturityInstruction.RENEW, null, null, null, null), f.teller).getId();
        deposit(id, "1000000", "fd-1");
        assertThat(f.accounts.get(id).getMaturityDate()).isEqualTo(LocalDate.now().plusMonths(12));
        assertThatThrownBy(() -> deposit(id, "1000", "fd-2")).hasMessageContaining("single deposit");
        assertThatThrownBy(() -> withdraw(id, "1000", "fd-3")).hasMessageContaining("break the deposit");

        BreakQuote q = f.service.breakQuote(id, f.teller);
        assertThat(q.getPenalty()).isEqualByComparingTo("20000");
        assertThat(q.getPayout()).isEqualByComparingTo("980000");
        f.service.breakDeposit(id, new CloseRequest("Medical emergency", Channel.BANK, "TRF-1"), f.teller);

        assertThat(f.accounts.get(id).getStatus()).isEqualTo(SavingsAccountStatus.CLOSED);
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("0");
        assertThat(f.allPostingsBalance()).isTrue();
    }

    @Test
    void endOfDayAccruesDailyAndCreditsInterestLessTaxAtMonthEnd() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "10"));
        UUID id = funded(v, "365000");
        YearMonth last = YearMonth.now().minusMonths(1);
        SavingsAccount a = f.accounts.get(id);
        a.setOpenedOn(last.atDay(1).minusDays(1));
        a.setLastAccrualDate(last.atDay(1).minusDays(1));
        f.transactions.values().forEach(t -> t.setBusinessDate(last.atDay(1).minusDays(1)));

        EndOfDayResult result = f.endOfDay.run(f.tenantId, last.atEndOfMonth(), null);

        int days = last.lengthOfMonth();
        BigDecimal interestAmount = new BigDecimal(100 * days); // 365,000 x 10% / 365 = 100 a day
        assertThat(result.getErrors()).isEmpty();
        assertThat(result.getInterestPostings()).isEqualTo(1);
        assertThat(a.getLedgerBalance()).isEqualByComparingTo(new BigDecimal("365000").add(interestAmount).subtract(interestAmount.divide(BigDecimal.TEN)));
        assertThat(a.getAccruedInterest()).isEqualByComparingTo("0");
        assertThat(a.getLastAccrualDate()).isEqualTo(last.atEndOfMonth());
        assertThat(f.allPostingsBalance()).isTrue();

        int postings = f.postings.size();
        f.endOfDay.run(f.tenantId, last.atEndOfMonth(), null); // repeating a date does nothing
        assertThat(f.postings).hasSize(postings);
    }

    @Test
    void endOfDayMakesQuietAccountsDormantAndDormantAccountsNeedApprovedReactivation() {
        SavingsTerms t = SavingsFixture.terms(null, null, "0");
        t.setDormancyMonths(6);
        UUID id = funded(f.product(ProductCategory.VOLUNTARY_SAVINGS, t), "10000");
        f.accounts.get(id).setLastCustomerActivityOn(LocalDate.now().minusMonths(7));

        assertThat(f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null).getMadeDormant()).isEqualTo(1);
        assertThatThrownBy(() -> withdraw(id, "100", "x")).hasMessageContaining("dormant");

        f.service.requestReactivation(id, "Customer returned with ID", f.teller);
        assertThatThrownBy(() -> f.service.approveReactivation(id, f.teller)).hasMessage("You cannot approve a change you made");
        assertThat(f.service.approveReactivation(id, f.manager).getStatus()).isEqualTo(SavingsAccountStatus.ACTIVE);
    }

    @Test
    void closingCreditsInterestChargesTheFeeAndPaysOutTheRest() {
        VersionResponse v = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "10"),
                SavingsFixture.fee(FeeType.CLOSURE, FeeBasis.FLAT, "1000", null));
        UUID id = funded(v, "50000");
        f.accounts.get(id).setAccruedInterest(new BigDecimal("123.456789"));
        f.service.placeHold(id, new HoldRequest(HoldType.HOLD, new BigDecimal("1"), "x", null, null, null), f.teller);
        assertThatThrownBy(() -> f.service.closeAccount(id, new CloseRequest("Moving away", Channel.CASH, null), f.teller)).hasMessageContaining("Release the holds");
        f.holds.values().forEach(h -> h.setStatus(HoldStatus.RELEASED));

        SavingsAccountResponse closed = f.service.closeAccount(id, new CloseRequest("Moving away", Channel.CASH, null), f.teller);

        assertThat(closed.getStatus()).isEqualTo(SavingsAccountStatus.CLOSED);
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("0");
        assertThat(f.transactions.values()).anySatisfy(t -> {
            assertThat(t.getType()).isEqualTo(TransactionType.WITHDRAWAL);
            assertThat(t.getAmount()).isEqualByComparingTo("49111.11"); // 50,000 + 123.46 interest - 12.35 tax - 1,000 fee
        });
        assertThat(f.allPostingsBalance()).isTrue();
    }

    @Test
    void anotherInstitutionsAccountIsNotFound() {
        UUID id = funded("1000");
        var other = new tz.com.microfinace.auth.services.AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN");

        assertThatThrownBy(() -> f.service.getAccount(id, other)).hasMessage("Savings account not found");
    }

    @Test
    void aWithdrawalPaidOutInAnotherCurrencyCostsTheAccountTheSellingRate() {
        UUID id = funded("1000000");
        when(f.fxRates.costOf(eq(f.tenantId), any(), argThat(a -> a.compareTo(new BigDecimal("100")) == 0), eq("USD"), eq("TZS")))
                .thenReturn(new tz.com.microfinace.fxReference.services.FxRates.Conversion(new BigDecimal("100"), "USD", new BigDecimal("263105"),
                        "TZS", new BigDecimal("2631.05"), new BigDecimal("2605"), new BigDecimal("2605")));
        when(f.fxBalancer.balance(eq(f.tenantId), any(), eq("TZS"), any(), any(), any())).thenAnswer(inv -> {
            List<PostingService.Line> lines = new ArrayList<>(inv.getArgument(3));
            lines.add(PostingService.Line.credit("4600", inv.getArgument(4), new BigDecimal("2605")));
            return lines;
        });

        assertThatThrownBy(() -> f.service.withdraw(id, new TransactionRequest(new BigDecimal("100"), Channel.CASH, null, null, null, null, "USD"), "fx-0", f.teller))
                .hasMessageContaining("Only bank transfers");
        TransactionResponse w = f.service.withdraw(id, new TransactionRequest(new BigDecimal("100"), Channel.BANK, "SWIFT-1", null, null, null, "USD"), "fx-1", f.teller);

        assertThat(w.getAmount()).isEqualByComparingTo("263105");
        assertThat(w.getOriginalAmount()).isEqualByComparingTo("100");
        assertThat(w.getOriginalCurrency()).isEqualTo("USD");
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("736895");
        PostingService.Posting journal = f.postings.get(f.postings.size() - 1);
        assertThat(journal.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1130");
            assertThat(l.currency()).isEqualTo("USD");
            assertThat(l.credit()).isEqualByComparingTo("100");
        }).anySatisfy(l -> assertThat(l.accountCode()).isEqualTo("4600"));
    }

    @Test
    void aWithdrawalHeldByAmlReservesTheMoneyUntilComplianceReleasesOrBlocksIt() {
        UUID id = funded("1000000");
        tz.com.microfinace.compliance.services.TransactionMonitor.Decision hold = new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(
                tz.com.microfinace.compliance.entities.AmlOutcome.HOLD, UUID.randomUUID(), 70, List.of("RAPID_IN_OUT"));
        doReturn(hold).when(f.monitor).check(argThat(c -> c.type().equals("SAVINGS_WITHDRAWAL")));
        int before = f.postings.size();

        TransactionResponse held = f.service.withdraw(id, new TransactionRequest(new BigDecimal("600000"), Channel.BANK, "TT-1", null, null, null, null), "w-held", f.teller);
        TransactionResponse other = f.service.withdraw(id, new TransactionRequest(new BigDecimal("100000"), Channel.BANK, "TT-2", null, null, null, null), "w-held-2", f.teller);

        assertThat(held.getStatus()).isEqualTo(TransactionStatus.HELD);
        assertThat(f.postings).hasSize(before);
        assertThat(f.service.getAccount(id, f.teller).getAvailableBalance()).as("both reserved").isEqualByComparingTo("300000");
        assertThatThrownBy(() -> f.service.approveWithdrawal(held.getId(), null, f.manager)).as("not the branch's to approve").isInstanceOf(RuntimeException.class);

        f.service.settleHeld(f.tenantId, "SAVINGS_WITHDRAWAL:w-held", true, f.manager.userId());
        f.service.settleHeld(f.tenantId, "SAVINGS_WITHDRAWAL:w-held-2", false, f.manager.userId());

        assertThat(f.service.getTransaction(held.getId(), f.teller).getStatus()).isEqualTo(TransactionStatus.POSTED);
        assertThat(f.accounts.get(id).getLedgerBalance()).isEqualByComparingTo("400000");
        TransactionResponse refused = f.service.getTransaction(other.getId(), f.teller);
        assertThat(refused.getStatus()).isEqualTo(TransactionStatus.REJECTED);
        assertThat(refused.getReviewComment()).as("no tipping-off").isEqualTo("Refused");

        doReturn(new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(tz.com.microfinace.compliance.entities.AmlOutcome.BLOCK, UUID.randomUUID(),
                95, List.of("SANCTIONS_CONFIRMED"))).when(f.monitor).check(argThat(c -> c.type().equals("SAVINGS_WITHDRAWAL")));
        assertThatThrownBy(() -> f.service.withdraw(id, new TransactionRequest(new BigDecimal("1000"), Channel.BANK, "TT-3", null, null, null, null), "w-3", f.teller))
                .hasMessage("The withdrawal cannot be processed; refer the customer to the branch manager");
    }

    private SavingsAccountResponse open(VersionResponse v) {
        return f.service.openAccount(new OpenAccountRequest(f.customerId, v.getProductId(), null, null, null, null, null, null, null), f.teller);
    }

    private UUID funded(String amount) {
        return funded(f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms(null, null, "6")), amount);
    }

    private UUID funded(VersionResponse v, String amount) {
        UUID id = open(v).getId();
        deposit(id, amount, "fund-" + id);
        return id;
    }

    private TransactionResponse deposit(UUID id, String amount, String key) {
        return f.service.deposit(id, new TransactionRequest(new BigDecimal(amount), Channel.CASH, null, null, null, null, null), key, f.teller);
    }

    private TransactionResponse withdraw(UUID id, String amount, String key) {
        return f.service.withdraw(id, new TransactionRequest(new BigDecimal(amount), Channel.CASH, null, null, null, null, null), key, f.teller);
    }
}
