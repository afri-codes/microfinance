package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.fieldOps.services.CommitteeDirectory;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.*;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class LoanServicesTest {
    private final LoanFixture f = new LoanFixture();

    @Test
    void aDraftShowsWhatIsMissingAndCannotBeSubmittedUntilItPasses() {
        ApplicationRequest r = f.request("1000000", 12);
        r.setGuarantors(List.of());
        r.setDocuments(List.of());
        r.setMonthlyIncome(null);
        f.savings = new BigDecimal("50000");

        ApplicationResponse draft = f.applicationService.create(r, f.officer);

        assertThat(draft.getOpenChecks()).anySatisfy(c -> assertThat(c).contains("savings of 50000 are below the required 10% (100000.00)"))
                .anySatisfy(c -> assertThat(c).contains("record the customer's monthly income"))
                .anySatisfy(c -> assertThat(c).contains("0 of 1 required guarantor"))
                .anySatisfy(c -> assertThat(c).contains("documents missing: NATIONAL_ID_OR_PASSPORT"));
        assertThat(draft.getInstalmentAmount()).isEqualByComparingTo("94559.60");
        assertThatThrownBy(() -> f.applicationService.submit(draft.getId(), f.officer)).hasMessageContaining("cannot be submitted");

        f.savings = new BigDecimal("200000");
        ApplicationResponse fixed = f.applicationService.update(draft.getId(), f.request("1000000", 12), f.officer);
        assertThat(fixed.getOpenChecks()).isEmpty();
        assertThat(f.applicationService.submit(draft.getId(), f.officer).getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
    }

    @Test
    void termsOutsideTheProductAndUnaffordableInstalmentsAreCaught() {
        ApplicationRequest r = f.request("9000000", 48);
        assertThat(f.applicationService.create(r, f.officer).getOpenChecks())
                .anySatisfy(c -> assertThat(c).contains("the amount must be 100000 to 5000000"))
                .anySatisfy(c -> assertThat(c).contains("the tenure must be 3 to 24"));

        ApplicationRequest tight = f.request("3000000", 6);
        tight.setMonthlyIncome(new BigDecimal("800000"));
        assertThat(f.applicationService.create(tight, f.officer).getOpenChecks())
                .anySatisfy(c -> assertThat(c).contains("is above 40% of net income (80000.00)"));
    }

    @Test
    void eachStepIsTakenBySomeoneElseAndTheDisbursementBalances() {
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        assertThatThrownBy(() -> f.applicationService.recommend(id, new RecommendationRequest(true, "ok"), f.officer)).hasMessage("You cannot approve a change you made");
        f.applicationService.recommend(id, new RecommendationRequest(true, "Stable shop income"), f.analyst);
        assertThatThrownBy(() -> f.applicationService.approve(id, null, f.analyst)).hasMessageContaining("recommended the loan cannot decide");
        ApplicationResponse approved = f.applicationService.approve(id, "Within policy", f.manager);
        assertThat(approved.getStatus()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(approved.getOfferExpiresOn()).isEqualTo(java.time.LocalDate.now().plusDays(14));
        f.applicationService.accept(id, f.officer);
        f.applicationService.requestDisbursement(id, new DisbursementRequest(Channel.MOBILE_MONEY, "MP-77"), f.operations);
        assertThatThrownBy(() -> f.applicationService.authoriseDisbursement(id, f.operations)).hasMessage("You cannot approve a change you made");

        LoanResponse loan = f.applicationService.authoriseDisbursement(id, f.manager);

        assertThat(loan.getSchedule()).hasSize(12);
        assertThat(loan.getPrincipalOutstanding()).isEqualByComparingTo("1000000");
        assertThat(loan.getLoanCycle()).isEqualTo(1);
        PostingService.Posting disbursement = f.postings.get(0);
        // 2% processing fee + 18% VAT = 23,600 kept; 976,400 paid out by mobile money
        assertThat(disbursement.lines()).extracting(PostingService.Line::accountCode).containsExactly("1210", "1140", "4200", "2320");
        assertThat(disbursement.lines().get(1).credit()).isEqualByComparingTo("976400");
        assertThat(f.balanced()).isTrue();
        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.DISBURSED);
    }

    @Test
    void aboveTheLimitTheCommitteeVotesUntilTheQuorumApproves() {
        f.settings = new LoanSettings(f.tenantId, new BigDecimal("500000"), new BigDecimal("40"), 14, "1120", "1140", "1130");
        when(f.committeeDirectory.committeeFor(any(), any())).thenReturn(Optional.of(new CommitteeDirectory.CommitteeView(UUID.randomUUID(),
                "Mwanza Credit Committee", 2, Set.of(f.member1.userId(), f.member2.userId(), f.manager.userId()))));
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "ok"), f.analyst);

        assertThatThrownBy(() -> f.applicationService.approve(id, null, f.operations)).hasMessageContaining("Only members of Mwanza Credit Committee");
        assertThat(f.applicationService.approve(id, "yes", f.member1).getStatus()).isEqualTo(ApplicationStatus.RECOMMENDED);
        assertThatThrownBy(() -> f.applicationService.approve(id, null, f.member1)).hasMessageContaining("already voted");
        ApplicationResponse decided = f.applicationService.approve(id, "yes", f.member2);

        assertThat(decided.getStatus()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(decided.getVotes()).hasSize(2);
    }

    @Test
    void repaymentsFollowTheProductOrderAndAreAppliedOnce() {
        Loan loan = f.disbursed("1000000", 12);
        f.postings.clear();
        RepaymentRequest r = new RepaymentRequest(new BigDecimal("94559.60"), Channel.MOBILE_MONEY, "MP-100", null);

        LoanTransactionResponse first = f.loanService.repay(loan.getId(), r, null, f.officer);
        LoanTransactionResponse again = f.loanService.repay(loan.getId(), r, null, f.officer);

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(first.getInterestPart()).isEqualByComparingTo("20000");
        assertThat(first.getPrincipalPart()).isEqualByComparingTo("74559.60");
        assertThat(f.schedule(loan).get(0).getStatus()).isEqualTo(InstalmentStatus.PAID);
        // paid before it fell due, so the interest is income now rather than a receivable
        assertThat(f.postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode)
                .containsExactly("1140", "4100", "1210"));
        assertThatThrownBy(() -> f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("5000000"), Channel.BANK, "X", null), null, f.officer))
                .hasMessageContaining("settlement quote");
    }

    @Test
    void endOfDayMakesInterestReceivableChargesPenaltiesAndCountsDaysPastDue() {
        Loan loan = f.disbursed("1000000", 12);
        f.ageLoan(loan, 3); // two instalments fell due before yesterday and nothing was paid
        f.postings.clear();

        LoanEndOfDayResult result = f.endOfDay.run(f.tenantId, java.time.LocalDate.now().minusDays(1), null);

        assertThat(result.getErrors()).isEmpty();
        assertThat(result.getInterestRecognised()).isEqualTo(2);
        assertThat(result.getPenaltiesCharged()).isGreaterThanOrEqualTo(1);
        assertThat(loan.getDpd()).isGreaterThan(28);
        assertThat(f.postings).allSatisfy(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1220", "4100"));
        LoanInstalment first = f.schedule(loan).get(0);
        assertThat(first.getPenaltyDue()).isEqualByComparingTo(first.getPrincipalDue().add(first.getInterestDue()).multiply(new BigDecimal("0.05")).setScale(2, java.math.RoundingMode.HALF_UP));

        // paying now clears the receivable and the penalty first
        f.postings.clear();
        LoanTransactionResponse paid = f.loanService.repay(loan.getId(), new RepaymentRequest(first.totalOutstanding(), Channel.BANK, "B-1", null), null, f.officer);
        assertThat(paid.getPenaltyPart()).isEqualByComparingTo(first.getPenaltyDue());
        assertThat(f.postings.get(0).lines()).extracting(PostingService.Line::accountCode).containsExactly("1130", "4300", "1220", "1210");
        assertThat(f.balanced()).isTrue();

        int before = f.postings.size();
        f.endOfDay.run(f.tenantId, java.time.LocalDate.now().minusDays(1), null); // repeating a date does nothing
        assertThat(f.postings).hasSize(before);
    }

    @Test
    void onlyTheLatestRepaymentIsReversedAndTheScheduleComesBack() {
        Loan loan = f.disbursed("1000000", 3);
        LoanTransactionResponse p1 = f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("200000"), Channel.BANK, "B-1", null), null, f.officer);
        LoanTransactionResponse p2 = f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("100000"), Channel.BANK, "B-2", null), null, f.officer);

        assertThatThrownBy(() -> f.loanService.requestReversal(p1.getId(), "Bounced", f.officer)).hasMessageContaining("reverse them first");
        f.loanService.requestReversal(p2.getId(), "Wrong loan", f.officer);
        assertThatThrownBy(() -> f.loanService.approveReversal(p2.getId(), f.officer)).hasMessage("You cannot approve a change you made");
        f.loanService.approveReversal(p2.getId(), f.manager);

        BigDecimal paid = f.schedule(loan).stream().map(i -> i.getPrincipalPaid().add(i.getInterestPaid())).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(paid).isEqualByComparingTo("200000");
        assertThat(f.transactions.get(p2.getId()).getStatus()).isEqualTo(LoanTransactionStatus.REVERSED);
    }

    @Test
    void earlySettlementChargesInterestToDateAndClosesTheLoan() {
        Loan loan = f.disbursed("1200000", 12);

        PayoffQuote q = f.loanService.payoffQuote(loan.getId(), f.officer);

        assertThat(q.getPrincipal()).isEqualByComparingTo("1200000");
        assertThat(q.getInterest()).isEqualByComparingTo("0"); // disbursed today: no interest earned yet
        assertThat(q.getSettlementFee()).isEqualByComparingTo("12000");
        assertThat(q.getInterestWaived()).isPositive();
        assertThatThrownBy(() -> f.loanService.settle(loan.getId(), new RepaymentRequest(new BigDecimal("1000"), Channel.BANK, "S-1", null), null, f.officer))
                .hasMessageContaining("settlement amount today is 1212000");

        f.loanService.settle(loan.getId(), new RepaymentRequest(q.getTotal(), Channel.BANK, "S-2", null), null, f.officer);

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(loan.getCloseReason()).isEqualTo(CloseReason.EARLY_SETTLED);
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void arrearsOnAnotherLoanBlockANewApplication() {
        Loan loan = f.disbursed("1000000", 12);
        loan.setDpd(15);

        assertThat(f.applicationService.create(f.request("500000", 6), f.officer).getOpenChecks())
                .anySatisfy(c -> assertThat(c).contains(loan.getLoanNo() + " is 15 days in arrears"));
    }

    @Test
    void anotherInstitutionsLoanIsNotFound() {
        Loan loan = f.disbursed("1000000", 12);
        var other = new tz.com.microfinace.auth.services.AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN");

        assertThatThrownBy(() -> f.loanService.get(loan.getId(), other)).hasMessage("Loan not found");
    }

    @Test
    void aPayoutHeldByAmlIsNotMadeUntilComplianceReleasesIt() {
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new tz.com.microfinace.loans.dto.RecommendationRequest(true, "Good cash flow"), f.analyst);
        f.applicationService.approve(id, null, f.manager);
        f.applicationService.accept(id, f.officer);
        f.applicationService.requestDisbursement(id, new tz.com.microfinace.loans.dto.DisbursementRequest(Channel.BANK, "TRF-9"), f.operations);
        doReturn(new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(tz.com.microfinace.compliance.entities.AmlOutcome.HOLD,
                UUID.randomUUID(), 60, List.of("SANCTIONS_POTENTIAL"))).when(f.monitor).check(argThat(c -> c.type().equals("LOAN_DISBURSEMENT")));

        assertThatThrownBy(() -> f.applicationService.authoriseDisbursement(id, f.manager)).hasMessageContaining("held for compliance review");
        assertThat(f.loans).isEmpty();

        doReturn(new tz.com.microfinace.compliance.services.TransactionMonitor.Decision(tz.com.microfinace.compliance.entities.AmlOutcome.ALLOW,
                null, 0, List.of())).when(f.monitor).check(argThat(c -> c.type().equals("LOAN_DISBURSEMENT")));
        assertThat(f.applicationService.authoriseDisbursement(id, f.manager).getStatus()).isEqualTo(LoanStatus.ACTIVE);
        verify(f.monitor, times(2)).check(argThat(c -> c.reference().equals("LOAN_DISBURSEMENT:" + id) && c.outbound()));
    }
}
