package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Auto-sweep (BP-13 step 6): a deposit to an account with auto-sweep on first pays the holder's overdue instalments,
 * oldest loan first, as far as the account's available balance allows: Dr savings, Cr offset clearing, then a loan
 * repayment by savings offset, each with its own reference. Runs after the deposit is committed, in its own
 * transaction, so a sweep that cannot be made never undoes the deposit.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutoSweep {
    private final SavingsDirectory savingsDirectory;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanService loanService;
    private final PlatformTransactionManager transactionManager;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(SavingsEvent e) {
        if (e.type() != SavingsEvent.Type.SAVINGS_DEPOSITED) return;
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            t.executeWithoutResult(s -> sweep(e.tenantId(), e.accountId()));
        } catch (Exception ex) {
            log.warn("AUTO_SWEEP from {} not made: {}", e.accountNo(), ex.getMessage());
        }
    }

    /** @return what was swept */
    BigDecimal sweep(UUID tenantId, UUID accountId) {
        SavingsDirectory.SweepSource source = savingsDirectory.sweepSource(tenantId, accountId).orElse(null);
        if (source == null || source.available().signum() <= 0) return BigDecimal.ZERO;
        AuthContext system = new AuthContext(null, tenantId, null, "SYSTEM");
        BigDecimal left = source.available(), swept = BigDecimal.ZERO;
        LocalDate today = LocalDate.now();
        List<Loan> loans = loanRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, source.customerId(), LoanStatus.ACTIVE).stream()
                .filter(l -> l.getCurrency().equals(source.currency())).sorted(Comparator.comparing(Loan::getDisbursedOn)).toList();
        for (Loan loan : loans) {
            if (left.signum() <= 0) break;
            BigDecimal overdue = overdue(instalmentRepository.findByLoanIdOrderByNumber(loan.getId()), today);
            BigDecimal take = left.min(overdue);
            if (take.signum() <= 0) continue;
            String ref = "SWEEP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            savingsDirectory.offsetForLoan(tenantId, source.accountId(), take, loan.getLoanNo(), ref, null);
            loanService.repay(loan.getId(), new RepaymentRequest(take, Channel.SAVINGS_OFFSET, ref, "Auto-sweep from " + source.accountNo()), "SWEEP:" + ref, system);
            log.info("AUTO_SWEEP {} from {} to overdue {}", take, source.accountNo(), loan.getLoanNo());
            left = left.subtract(take);
            swept = swept.add(take);
        }
        return swept;
    }

    static BigDecimal overdue(List<LoanInstalment> schedule, LocalDate today) {
        return schedule.stream().filter(i -> !i.getDueDate().isAfter(today))
                .map(i -> i.getPrincipalDue().subtract(i.getPrincipalPaid()).add(i.getInterestDue()).subtract(i.getInterestPaid())
                        .add(i.getFeeDue()).subtract(i.getFeePaid()).add(i.getPenaltyDue()).subtract(i.getPenaltyPaid()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).max(BigDecimal.ZERO);
    }
}
