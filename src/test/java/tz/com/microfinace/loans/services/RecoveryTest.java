package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanWriteOffRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RecoveryTest {

    @Test
    void aNonPerformingLoansInterestGoesToSuspenseAndBecomesIncomeOnlyWhenPaid() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1000000", 12);
        f.ageLoan(loan, 5); // five instalments fell due and none was paid: well past 90 days by now
        f.postings.clear();

        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);

        List<LoanInstalment> schedule = f.schedule(loan);
        BigDecimal suspended = schedule.stream().map(LoanInstalment::getInterestSuspended).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal recognised = schedule.stream().map(LoanInstalment::getInterestRecognised).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(suspended).as("all unpaid interest is in suspense once the loan is non-performing").isEqualByComparingTo(recognised).isPositive();
        PostingService.Posting moved = f.postings.stream().filter(p -> p.eventType().equals("LOAN_INTEREST_SUSPENDED")).findFirst().orElseThrow();
        assertThat(moved.lines()).extracting(PostingService.Line::accountCode).containsExactly("4100", "2420");
        assertThat(f.postings).filteredOn(p -> p.eventType().equals("LOAN_INTEREST_ACCRUED") && p.description().contains("non-accrual"))
                .allSatisfy(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1220", "2420"));

        BigDecimal first = schedule.get(0).totalOutstanding();
        f.postings.clear();
        f.loanService.repay(loan.getId(), new RepaymentRequest(first, Channel.BANK, "LATE-1", null), null, f.officer);
        PostingService.Posting paid = f.postings.stream().filter(p -> p.eventType().equals("REPAYMENT_POSTED")).findFirst().orElseThrow();
        BigDecimal released = schedule.get(0).getInterestDue();
        assertThat(paid.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("2420");
            assertThat(l.debit()).isEqualByComparingTo(released);
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("4100");
            assertThat(l.credit()).isEqualByComparingTo(released);
        });
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void aWriteOffNeedsDistinctApproversThenRecoveriesAreIncome() {
        LoanFixture f = new LoanFixture();
        Loan loan = f.disbursed("1500000", 12);
        f.ageLoan(loan, 8);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        LoanWriteOffRepository repo = mock(LoanWriteOffRepository.class);
        Map<UUID, LoanWriteOff> stored = new HashMap<>();
        when(repo.save(any())).thenAnswer(inv -> { LoanWriteOff w = inv.getArgument(0); if (w.getId() == null) w.setId(UUID.randomUUID()); stored.put(w.getId(), w); return w; });
        when(repo.findByIdAndTenantId(any(), eq(f.tenantId))).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.getArgument(0))));
        when(repo.findFirstByTenantIdAndLoanIdAndStatusIn(eq(f.tenantId), any(), any())).thenAnswer(inv -> stored.values().stream()
                .filter(w -> w.getLoanId().equals(inv.getArgument(1)) && ((Collection<?>) inv.getArgument(2)).contains(w.getStatus())).findFirst());
        LedgerBalances balances = mock(LedgerBalances.class);
        when(balances.balanceByBranch(f.tenantId, "1290", Book.IFRS)).thenReturn(Map.of(f.branch, new BigDecimal("-600000"))); // 600,000 provided
        LoanWriteOffService service = new LoanWriteOffService(repo, f.loanRepository, f.instalmentRepository, f.transactionRepository, f.book, f.productCatalog,
                balances, mock(ApplicationEventPublisher.class));

        assertThat(service.candidates(null, f.officer)).singleElement().satisfies(c -> assertThat(c.dpd()).isGreaterThanOrEqualTo(180));
        LoanWriteOff w = service.recommend(loan.getId(), new LoanWriteOffService.WriteOffRequest("Borrower left the region; guarantors insolvent",
                "3 letters, guarantor notices, 2 broken promises"), f.officer);
        assertThat(w.getApprovalsRequired()).as("1,000,000 to 10,000,000: two approvers").isEqualTo(2);
        assertThatThrownBy(() -> service.approve(w.getId(), null, f.officer)).hasMessage("You cannot approve a change you made");
        service.approve(w.getId(), null, f.manager);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThatThrownBy(() -> service.approve(w.getId(), null, f.manager)).hasMessageContaining("another approver");
        f.postings.clear();
        service.approve(w.getId(), "Board credit committee minute 14/2026", f.analyst);

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.WRITTEN_OFF);
        PostingService.Posting j = f.postings.stream().filter(p -> p.eventType().equals("LOAN_WRITTEN_OFF")).findFirst().orElseThrow();
        assertThat(j.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1290");
            assertThat(l.debit()).isEqualByComparingTo("600000"); // what the allowance holds
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1210");
            assertThat(l.credit()).isEqualByComparingTo(w.getAmountPrincipal());
        }).anySatisfy(l -> assertThat(l.accountCode()).isEqualTo("2420")).anySatisfy(l -> assertThat(l.accountCode()).isEqualTo("5300"));
        assertThat(f.balanced()).isTrue();

        assertThatThrownBy(() -> f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("1000"), Channel.BANK, "X", null), null, f.officer))
                .isInstanceOf(RuntimeException.class);
        f.postings.clear();
        service.recover(loan.getId(), new RepaymentRequest(new BigDecimal("50000"), Channel.BANK, "REC-1", null), null, f.officer);
        service.recover(loan.getId(), new RepaymentRequest(new BigDecimal("50000"), Channel.BANK, "REC-1", null), null, f.officer); // retried: once
        assertThat(f.postings).singleElement().satisfies(p -> assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactly("1130", "4400"));
        assertThat(w.getRecoveredAmount()).isEqualByComparingTo("50000");
    }
}
