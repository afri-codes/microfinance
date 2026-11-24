package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.product.entities.ProductFee;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class EirTest {

    @Test
    void theEffectiveRateDiscountsTheInstalmentsToTheNetAmountAndReleasesEveryFeeShilling() {
        // 1,000,000 over 12 months at 2% a month, equal instalments of 94,559.60; 20,000 of fees deferred
        List<BigDecimal> principal = new java.util.ArrayList<>(), interest = new java.util.ArrayList<>();
        BigDecimal balance = new BigDecimal("1000000");
        for (int k = 0; k < 12; k++) {
            BigDecimal i = balance.multiply(new BigDecimal("0.02")).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal p = k == 11 ? balance : new BigDecimal("94559.60").subtract(i);
            principal.add(p);
            interest.add(i);
            balance = balance.subtract(p);
        }
        EirSchedule.Result r = EirSchedule.compute(new BigDecimal("1000000"), new BigDecimal("20000"), principal, interest, 2);

        assertThat(r.periodicRate()).isBetween(new BigDecimal("0.0230"), new BigDecimal("0.0240")); // above the 2% contractual rate
        assertThat(r.release().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("20000");
        assertThat(r.release().get(0)).as("front-loaded, like the interest").isGreaterThan(r.release().get(10));
        assertThat(EirSchedule.compute(new BigDecimal("1000"), BigDecimal.ZERO, principal, interest, 2).periodicRate()).isNull();
    }

    @Test
    void yieldFeesAreDeferredReleasedOnDueDatesAndTheRestOnEarlySettlement() {
        LoanFixture f = new LoanFixture();
        ProductFee proc = f.product.getFees().get(0);
        proc.setEirIncluded(true);
        Loan loan = f.disbursed("1000000", 12);

        PostingService.Posting disbursement = f.postings.get(f.postings.size() - 1);
        assertThat(disbursement.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("2700");
            assertThat(l.credit()).isEqualByComparingTo("20000"); // 2% of 1,000,000, deferred (the 18% tax stays payable)
        }).noneSatisfy(l -> assertThat(l.accountCode()).isEqualTo("4200"));
        assertThat(loan.getDeferredFees()).isEqualByComparingTo("20000");
        assertThat(loan.getEirRate()).isGreaterThan(new BigDecimal("0.02"));
        List<LoanInstalment> schedule = f.schedule(loan);
        assertThat(schedule.stream().map(LoanInstalment::getFeeAmortisation).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("20000");

        f.ageLoan(loan, 3); // two instalments fell due before yesterday
        f.postings.clear();
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        BigDecimal firstTwo = schedule.get(0).getFeeAmortisation().add(schedule.get(1).getFeeAmortisation());
        assertThat(f.postings).filteredOn(p -> p.lines().get(0).accountCode().equals("2700")).hasSize(2)
                .allSatisfy(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("2700", "4100"));
        assertThat(loan.getDeferredReleased()).isEqualByComparingTo(firstTwo);
        int before = f.postings.size();
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        assertThat(f.postings).as("released once").hasSize(before);

        var quote = f.loanService.payoffQuote(loan.getId(), f.officer);
        f.loanService.settle(loan.getId(), new RepaymentRequest(quote.getTotal(), Channel.BANK, "S-1", null), null, f.officer);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(loan.getDeferredReleased()).as("the rest at closure").isEqualByComparingTo("20000");
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void payingAheadReleasesTheFeesOfTheCashFlowsReceivedAndAReversalDefersThemAgain() {
        LoanFixture f = new LoanFixture();
        f.product.getFees().get(0).setEirIncluded(true);
        Loan loan = f.disbursed("1000000", 12);
        List<LoanInstalment> schedule = f.schedule(loan);
        BigDecimal threeInstalments = schedule.subList(0, 3).stream().map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        f.postings.clear();

        var paid = f.loanService.repay(loan.getId(), new RepaymentRequest(threeInstalments, Channel.BANK, "AHEAD-1", null), null, f.officer);

        PostingService.Posting remeasured = f.postings.stream().filter(p -> p.eventType().equals("LOAN_EIR_REMEASURED")).findFirst().orElseThrow();
        assertThat(remeasured.lines()).extracting(PostingService.Line::accountCode).containsExactly("2700", "4100");
        BigDecimal released = remeasured.lines().get(0).debit();
        BigDecimal firstThree = schedule.subList(0, 3).stream().map(LoanInstalment::getFeeAmortisation).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(released).as("the three instalments' share: those cash flows are no longer expected").isEqualByComparingTo(firstThree);
        BigDecimal stillToRelease = schedule.stream().map(i -> i.getFeeAmortisation().subtract(i.getFeeAmortised())).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(loan.getDeferredFees().subtract(loan.getDeferredReleased())).as("what the loan still owes the ledger").isEqualByComparingTo(stillToRelease);
        assertThat(schedule.subList(0, 3)).allSatisfy(i -> assertThat(i.getFeeAmortised()).isEqualByComparingTo(i.getFeeAmortisation()));

        f.loanService.requestReversal(paid.getId(), "Bounced", f.officer);
        f.loanService.approveReversal(paid.getId(), f.manager);
        assertThat(f.postings).filteredOn(p -> p.eventType().equals("LOAN_EIR_REMEASURED")).hasSize(2)
                .last().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("4100", "2700"));
        assertThat(loan.getDeferredReleased()).as("all deferred again").isZero();
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void underTheReleasePolicyAnyPaymentAheadReleasesEverythingLeft() {
        LoanFixture f = new LoanFixture();
        f.product.getFees().get(0).setEirIncluded(true);
        f.settings = new LoanSettings(f.tenantId, null, BigDecimal.valueOf(40), 14, "1120", "1140", "1130", EirPrepayment.RELEASE);
        Loan loan = f.disbursed("1000000", 12);
        BigDecimal first = f.schedule(loan).get(0).totalOutstanding();

        f.loanService.repay(loan.getId(), new RepaymentRequest(first, Channel.BANK, "AHEAD-2", null), null, f.officer);

        assertThat(loan.getDeferredReleased()).isEqualByComparingTo("20000");
        assertThat(f.schedule(loan)).allSatisfy(i -> assertThat(i.getFeeAmortisation()).isEqualByComparingTo(i.getFeeAmortised()));
    }
}
