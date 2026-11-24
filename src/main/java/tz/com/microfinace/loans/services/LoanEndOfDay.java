package tz.com.microfinace.loans.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.loans.dto.LoanEndOfDayResult;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.PenaltyBasis;
import tz.com.microfinace.product.entities.ProductPenalty;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static tz.com.microfinace.loans.services.LoanBook.HUNDRED;
import static tz.com.microfinace.loans.services.LoanBook.round;

/**
 * Loans end-of-day for one institution and one completed date (BP-34): interest falling due goes to interest receivable,
 * late-payment penalties are charged per the product's rules, and days past due are updated. Missed days are caught up;
 * running a date twice changes nothing. Each loan runs in its own transaction.
 */
@Service
@Slf4j
public class LoanEndOfDay {
    /** Above this many days past due a loan is non-performing: no interest income until paid (BP-27). */
    @org.springframework.beans.factory.annotation.Value("${loans.npl-dpd:90}")
    int nplDays = 90;
    static final int BATCH = 50;
    /** Batches worked at the same time; 1 runs them one after the other (tests that build it by hand). */
    int parallelism = 1;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    private final TransactionTemplate perLoan;

    @org.springframework.beans.factory.annotation.Autowired
    private tz.com.microfinace.loans.repositories.LendingRulesRepository rulesRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Value("${eod.parallelism:4}")
    void setParallelism(int parallelism) {
        this.parallelism = Math.max(1, parallelism);
    }

    /** For tests that build it by hand. */
    void wire(tz.com.microfinace.loans.repositories.LendingRulesRepository rules, org.springframework.context.ApplicationEventPublisher publisher) {
        this.rulesRepository = rules;
        this.eventPublisher = publisher;
    }

    public LoanEndOfDay(LoanRepository loanRepository, LoanInstalmentRepository instalmentRepository, LoanBook book, ProductCatalog productCatalog,
                        PlatformTransactionManager transactionManager) {
        this.loanRepository = loanRepository;
        this.instalmentRepository = instalmentRepository;
        this.book = book;
        this.productCatalog = productCatalog;
        this.perLoan = new TransactionTemplate(transactionManager);
        this.perLoan.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public LoanEndOfDayResult run(UUID tenantId, LocalDate date, UUID actorId) {
        LoanEndOfDayResult result = new LoanEndOfDayResult();
        result.setDate(date);
        Map<UUID, VersionResponse> versions = new java.util.concurrent.ConcurrentHashMap<>();
        // 50 loans per transaction, several batches at a time (loans do not depend on each other); a batch that fails
        // is redone one loan at a time, so one bad loan cannot stop the rest
        List<Loan> loans = loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE);
        tz.com.microfinace.common.ParallelBatches.run(loans, BATCH, parallelism, batch -> {
            LoanEndOfDayResult part = new LoanEndOfDayResult();
            try {
                perLoan.executeWithoutResult(status -> batch.forEach(l -> {
                    process(l.getId(), date, actorId, versions, part);
                    // written out and let go: a session holding the whole batch is dirty-checked before every query
                    entityManager.flush();
                    entityManager.clear();
                }));
                synchronized (result) {
                    result.add(part);
                }
            } catch (RuntimeException batchFailed) {
                for (Loan listed : batch) {
                    LoanEndOfDayResult one = new LoanEndOfDayResult();
                    try {
                        perLoan.executeWithoutResult(status -> process(listed.getId(), date, actorId, versions, one));
                        synchronized (result) {
                            result.add(one);
                        }
                    } catch (RuntimeException e) {
                        log.error("Loans end-of-day {} failed for {}: {}", date, listed.getLoanNo(), e.getMessage());
                        synchronized (result) {
                            result.getErrors().add(listed.getLoanNo() + ": " + e.getMessage());
                        }
                    }
                }
            }
        });
        // the loans listed above may still sit in this thread's session (a request keeps one open) at the versions they
        // had before the batches changed them on other threads: let them go so what follows reads them afresh
        entityManager.clear();
        // Murabaha contracts closed today (settled, written off, cancelled): any deferred profit left is given up
        for (Loan closed : loanRepository.findClosedWithDeferredProfit(tenantId)) {
            perLoan.executeWithoutResult(status -> {
                Loan l = loanRepository.findById(closed.getId()).orElseThrow();
                VersionResponse v = versions.computeIfAbsent(l.getProductVersionId(), id -> productCatalog.getVersion(l.getTenantId(), id));
                book.syncDeferredProfit(l, v, instalmentRepository.findByLoanIdOrderByNumber(l.getId()), date, actorId);
                loanRepository.save(l);
            });
        }
        log.info("Loans end-of-day {} for tenant {}: {}", date, tenantId, result);
        return result;
    }

    private void process(UUID loanId, LocalDate date, UUID actorId, Map<UUID, VersionResponse> versions, LoanEndOfDayResult result) {
        Loan loan = loanRepository.findById(loanId).orElseThrow();
        VersionResponse v = versions.computeIfAbsent(loan.getProductVersionId(), id -> productCatalog.getVersion(loan.getTenantId(), id));
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        LocalDate from = loan.getLastProcessedDate() == null ? loan.getDisbursedOn().plusDays(1) : loan.getLastProcessedDate().plusDays(1);
        if (from.isAfter(date)) return;
        for (LocalDate day = from; !day.isAfter(date); day = day.plusDays(1)) {
            boolean npl = LoanBook.dpd(schedule, day) > nplDays;
            if (npl) suspend(loan, v, schedule, day, actorId);
            for (LoanInstalment i : schedule) {
                if (i.getDueDate().equals(day) && recogniseInterest(loan, v, i, day, npl, actorId)) {
                    result.setInterestRecognised(result.getInterestRecognised() + 1);
                }
                if (i.getDueDate().equals(day)) {
                    // EIR (BP-55): this period's share of the deferred fees becomes interest income, paid or not
                    BigDecimal due = i.getFeeAmortisation().subtract(i.getFeeAmortised());
                    book.releaseDeferred(loan, v, due, "LOAN_EIR_RELEASE:" + i.getId(), "Deferred fees released, instalment " + i.getNumber() + " of", day, actorId);
                    if (due.signum() > 0) i.setFeeAmortised(i.getFeeAmortisation());
                }
                if (i.getDueDate().equals(day) && loan.getClassificationFloorDpd() != null) cure(loan, i, day, actorId);
                if (i.getDueDate().isBefore(day) && chargePenalty(loan, v, i, day)) {
                    result.setPenaltiesCharged(result.getPenaltiesCharged() + 1);
                }
            }
        }
        book.syncDeferredProfit(loan, v, schedule, date, actorId);
        instalmentRepository.saveAll(schedule);
        loan.setDpd(LoanBook.dpd(schedule, date.plusDays(1)));
        if (loan.getDpd() > 0) result.setOverdueLoans(result.getOverdueLoans() + 1);
        loan.setLastProcessedDate(date);
        loanRepository.save(loan);
        result.setLoansProcessed(result.getLoansProcessed() + 1);
    }

    /** On the due date the unpaid interest becomes receivable: Dr Interest receivable; Cr Interest income. */
    private boolean recogniseInterest(Loan loan, VersionResponse v, LoanInstalment i, LocalDate day, boolean npl, UUID actorId) {
        // what is due and neither paid nor already on the books (a restructure can carry recognised interest onto an instalment)
        BigDecimal unpaid = i.getInterestDue().subtract(i.getInterestPaid()).subtract(i.getInterestRecognised());
        if (unpaid.signum() <= 0) return false;
        // a non-performing loan's interest is not income until paid: it goes to suspense (BP-27, FR-COL-02)
        // Islamic (BP-67): the instalment's share of the fixed profit is earned; nothing accrues with time
        boolean islamic = LoanBook.islamic(v) != null;
        book.post(loan, "LOAN_INTEREST_DUE:" + i.getId(), islamic ? "ISLAMIC_PROFIT_EARNED" : "LOAN_INTEREST_ACCRUED",
                (islamic ? "Profit earned" : "Interest due") + (npl ? " (non-accrual, to suspense)" : "") + ", instalment "
                + i.getNumber() + " of", day, List.of(
                book.debit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), unpaid),
                book.credit(loan, book.gl(v, npl ? GlRole.INTEREST_SUSPENSE : GlRole.INTEREST_INCOME), unpaid)), actorId);
        i.setInterestRecognised(i.getInterestRecognised().add(unpaid));
        if (npl) i.setInterestSuspended(i.getInterestSuspended().add(unpaid));
        return true;
    }

    /**
     * A restructured loan keeps its risk class until it shows it can pay (BP-24): each instalment paid in full by its due
     * date counts; a late one starts the count again; enough in a row and the class floor goes.
     */
    private void cure(Loan loan, LoanInstalment i, LocalDate day, UUID actorId) {
        boolean onTime = i.totalOutstanding().signum() == 0 && i.getPaidOn() != null && !i.getPaidOn().isAfter(i.getDueDate());
        int count = onTime ? Optional.ofNullable(loan.getOnTimeSinceRestructure()).orElse(0) + 1 : 0;
        loan.setOnTimeSinceRestructure(count);
        int needed = rulesRepository == null ? 3
                : rulesRepository.findByTenantId(loan.getTenantId()).map(tz.com.microfinace.loans.entities.LendingRules::getCureOnTimePayments).orElse(3);
        if (count >= needed) {
            loan.setClassificationFloorDpd(null);
            if (eventPublisher != null) eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_RESTRUCTURE_CURED, loan.getTenantId(), loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                    null, actorId));
        }
    }

    /** On becoming non-performing, unpaid interest already taken to income moves to suspense (Dr interest income; Cr interest in suspense). */
    private void suspend(Loan loan, VersionResponse v, List<LoanInstalment> schedule, LocalDate day, UUID actorId) {
        BigDecimal amount = BigDecimal.ZERO;
        for (LoanInstalment i : schedule) {
            BigDecimal move = i.getInterestRecognised().subtract(i.getInterestSuspended());
            if (move.signum() <= 0) continue;
            i.setInterestSuspended(i.getInterestSuspended().add(move));
            amount = amount.add(move);
        }
        if (amount.signum() <= 0) return;
        book.post(loan, "LOAN_NPL:" + loan.getId() + ":" + day, "LOAN_INTEREST_SUSPENDED", "Interest moved to suspense: non-performing", day, List.of(
                book.debit(loan, book.gl(v, GlRole.INTEREST_INCOME), amount),
                book.credit(loan, book.gl(v, GlRole.INTEREST_SUSPENSE), amount)), actorId);
    }

    /**
     * Late-payment penalty (BP-05 step 4): from trigger days past due plus grace days, at the rule's frequency, capped per
     * instalment. Penalties are income when paid (cash basis), so charging them posts nothing.
     */
    private boolean chargePenalty(Loan loan, VersionResponse v, LoanInstalment i, LocalDate day) {
        BigDecimal overdue = i.principalOutstanding().add(i.interestOutstanding());
        if (overdue.signum() <= 0 || v.getPenalties() == null || Boolean.TRUE.equals(i.getPenaltyPaused())) return false; // disputed: BP-43
        long daysLate = ChronoUnit.DAYS.between(i.getDueDate(), day);
        boolean charged = false;
        for (ProductPenalty p : v.getPenalties()) {
            int startsAt = p.getTriggerDpd() + Optional.ofNullable(p.getGraceDays()).orElse(0);
            if (daysLate < startsAt) continue;
            LocalDate last = i.getLastPenaltyOn();
            boolean due = switch (p.getFrequency()) {
                case ONCE -> last == null;
                case DAILY -> last == null || last.isBefore(day);
                case WEEKLY -> last == null || !last.plusWeeks(1).isAfter(day);
                case MONTHLY -> last == null || !last.plusMonths(1).isAfter(day);
            };
            if (!due) continue;
            BigDecimal amount = p.getBasis() == PenaltyBasis.FLAT ? p.getValue()
                    : overdue.multiply(p.getValue(), MathContext.DECIMAL64).divide(HUNDRED, MathContext.DECIMAL64);
            amount = round(amount, loan.getCurrency());
            if (p.getCap() != null) amount = amount.min(p.getCap().subtract(i.getPenaltyDue()).max(BigDecimal.ZERO));
            if (amount.signum() <= 0) continue;
            i.setPenaltyDue(i.getPenaltyDue().add(amount));
            i.setLastPenaltyOn(day);
            i.refreshStatus(day);
            charged = true;
        }
        return charged;
    }
}
