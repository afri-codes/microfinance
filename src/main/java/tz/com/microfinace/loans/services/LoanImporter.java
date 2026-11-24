package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.ProductFamily;
import tz.com.microfinace.product.entities.RepaymentFrequency;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Data migration (E-19): brings over a running loan with its legacy schedule and what was paid on it. The loan continues
 * from cut-over like one disbursed here: interest of instalments already due and unpaid is in interest receivable (as the
 * end-of-day would have put it on each due date), later interest becomes receivable on its due date, and days past due
 * and penalties carry on. A DISBURSED application marked as migrated stands behind each loan. The journal is the
 * caller's: the loan's ledger lines are returned so the migration posts one opening journal for the whole batch.
 */
@Component
@RequiredArgsConstructor
public class LoanImporter {
    private final LoanApplicationRepository applicationRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final CustomerService customerService;
    private final OrgUnitDirectory orgUnitDirectory;
    private final ProductCatalog productCatalog;
    private final LoanBook book;

    public record Instalment(int number, LocalDate dueDate, BigDecimal principalDue, BigDecimal interestDue, BigDecimal feeDue,
                             BigDecimal penaltyDue, BigDecimal principalPaid, BigDecimal interestPaid, BigDecimal feePaid, BigDecimal penaltyPaid) {
    }

    /** @param branchId null = the customer's branch; officerId null = the customer's officer */
    public record Import(UUID tenantId, UUID customerId, UUID productId, UUID branchId, UUID officerId, BigDecimal principal, BigDecimal rate,
                         int tenure, RepaymentFrequency frequency, LocalDate disbursedOn, LocalDate cutOverDate, List<Instalment> schedule,
                         String legacyRef, UUID actorId) {
    }

    public record Imported(UUID loanId, String loanNo, String currency, BigDecimal principalOutstanding, BigDecimal interestReceivable,
                           int dpd, List<PostingService.Line> ledgerLines) {
    }

    @Transactional
    public Imported importLoan(Import in) {
        CustomerProductView customer = customerService.getForProducts(in.tenantId(), in.customerId());
        if (!customer.isActive()) {
            throw new AfriException(customer.displayName() + " is " + customer.status(), ResponseEnum.VALIDATION_ERROR);
        }
        UUID branchId = in.branchId() != null ? in.branchId() : customer.branchId();
        UUID officerId = in.officerId() != null ? in.officerId() : customer.officerId();
        if (branchId == null || officerId == null) {
            throw new AfriException("Give the branch and the loan officer", ResponseEnum.VALIDATION_ERROR);
        }
        orgUnitDirectory.requireOperatingUnit(in.tenantId(), branchId);
        // The terms in force when the account starts running on the platform: the day after cut-over, or today when the
        // products were set up after the cut-over date (a pilot configures its products while preparing the migration)
        LocalDate onPlatform = in.cutOverDate().plusDays(1).isAfter(LocalDate.now()) ? in.cutOverDate().plusDays(1) : LocalDate.now();
        VersionResponse v = productCatalog.requireSellable(in.tenantId(), in.productId(), branchId, onPlatform);
        if (v.getFamily() != ProductFamily.LOAN) {
            throw new AfriException(v.getProductName() + " is not a loan product", ResponseEnum.VALIDATION_ERROR);
        }
        if (in.principal() == null || in.principal().signum() <= 0 || in.rate() == null || in.rate().signum() < 0 || in.tenure() <= 0
                || in.frequency() == null) {
            throw new AfriException("Give the principal, rate, tenure and repayment frequency", ResponseEnum.VALIDATION_ERROR);
        }
        if (in.disbursedOn() == null || in.disbursedOn().isAfter(in.cutOverDate())) {
            throw new AfriException("The disbursement date must be on or before the cut-over date", ResponseEnum.VALIDATION_ERROR);
        }
        List<Instalment> schedule = checkSchedule(in);

        LoanApplication a = new LoanApplication();
        a.setTenantId(in.tenantId());
        a.setApplicationNo(DocumentNumbers.next("LA", no -> applicationRepository.existsByTenantIdAndApplicationNo(in.tenantId(), no)));
        a.setCustomerId(customer.id());
        a.setProductId(v.getProductId());
        a.setProductVersionId(v.getId());
        a.setBranchId(branchId);
        a.setOfficerId(officerId);
        a.setCurrency(v.getCurrency());
        a.setAmount(in.principal());
        a.setTenure(in.tenure());
        a.setFrequency(in.frequency());
        a.setRate(in.rate());
        a.setPurpose("Migrated from legacy loan " + in.legacyRef());
        a.setStatus(ApplicationStatus.DISBURSED);
        a.setCreatedBy(in.actorId());
        a = applicationRepository.save(a);

        Loan loan = new Loan();
        loan.setTenantId(in.tenantId());
        loan.setLoanNo(DocumentNumbers.next("LN", no -> loanRepository.existsByTenantIdAndLoanNo(in.tenantId(), no)));
        loan.setApplicationId(a.getId());
        loan.setCustomerId(customer.id());
        loan.setProductId(v.getProductId());
        loan.setProductVersionId(v.getId());
        loan.setBranchId(branchId);
        loan.setOfficerId(officerId);
        loan.setCurrency(v.getCurrency());
        loan.setPrincipal(in.principal());
        loan.setRate(in.rate());
        loan.setInterestMethod(v.getLoanTerms().getInterestMethod());
        loan.setFrequency(in.frequency());
        loan.setTenure(in.tenure());
        loan.setDisbursedOn(in.disbursedOn());
        loan.setMaturityDate(schedule.get(schedule.size() - 1).dueDate());
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setLoanCycle((int) loanRepository.countByTenantIdAndCustomerId(in.tenantId(), customer.id()) + 1);
        loan.setLastProcessedDate(in.cutOverDate());
        loan.setCreatedBy(in.actorId());
        loan = loanRepository.save(loan);
        a.setLoanId(loan.getId());
        applicationRepository.save(a);

        List<LoanInstalment> rows = new ArrayList<>();
        BigDecimal principalOutstanding = BigDecimal.ZERO, receivable = BigDecimal.ZERO;
        for (Instalment s : schedule) {
            LoanInstalment i = new LoanInstalment();
            i.setLoanId(loan.getId());
            i.setNumber(s.number());
            i.setDueDate(s.dueDate());
            i.setPrincipalDue(s.principalDue());
            i.setInterestDue(s.interestDue());
            i.setFeeDue(s.feeDue());
            i.setPenaltyDue(s.penaltyDue());
            i.setPrincipalPaid(s.principalPaid());
            i.setInterestPaid(s.interestPaid());
            i.setFeePaid(s.feePaid());
            i.setPenaltyPaid(s.penaltyPaid());
            // Due on or before cut-over: the unpaid interest is already receivable; the rest becomes receivable on its due date
            BigDecimal recognised = s.dueDate().isAfter(in.cutOverDate()) ? BigDecimal.ZERO : i.interestOutstanding();
            i.setInterestRecognised(recognised);
            i.setLastPenaltyOn(s.penaltyDue().signum() > 0 ? in.cutOverDate() : null);
            i.refreshStatus(s.dueDate().isAfter(in.cutOverDate()) ? in.cutOverDate() : s.dueDate());
            rows.add(i);
            principalOutstanding = principalOutstanding.add(i.principalOutstanding());
            receivable = receivable.add(recognised);
        }
        instalmentRepository.saveAll(rows);
        loan.setDpd(LoanBook.dpd(rows, in.cutOverDate().plusDays(1)));
        loan = loanRepository.save(loan);

        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.MIGRATED_BALANCE, principalOutstanding, null, in.cutOverDate(), in.actorId());
        t.setPrincipalPart(principalOutstanding);
        t.setInterestPart(receivable);
        t.setExternalRef(in.legacyRef());
        t.setIdempotencyKey("MIGRATED:" + loan.getId());
        t.setNarration("Outstanding balance brought forward from legacy loan " + in.legacyRef());
        transactionRepository.save(t);

        // Dr loan portfolio and interest receivable; the migration offsets them against its clearing account
        List<PostingService.Line> lines = List.of(book.debit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), principalOutstanding),
                book.debit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), receivable));
        return new Imported(loan.getId(), loan.getLoanNo(), loan.getCurrency(), principalOutstanding, receivable, loan.getDpd(), lines);
    }

    /** Numbered 1..n, due dates rising after disbursement, nothing paid beyond what was due, principal adding up, money still owed. */
    static List<Instalment> checkSchedule(Import in) {
        if (in.schedule() == null || in.schedule().isEmpty()) {
            throw new AfriException("The loan has no schedule lines", ResponseEnum.VALIDATION_ERROR);
        }
        List<Instalment> s = in.schedule().stream().map(LoanImporter::zeroes).sorted(Comparator.comparingInt(Instalment::number)).toList();
        LocalDate previous = in.disbursedOn();
        BigDecimal principal = BigDecimal.ZERO, outstanding = BigDecimal.ZERO;
        for (int k = 0; k < s.size(); k++) {
            Instalment i = s.get(k);
            if (i.number() != k + 1) throw new AfriException("Schedule lines must be numbered 1 to " + s.size(), ResponseEnum.VALIDATION_ERROR);
            if (i.dueDate() == null || !i.dueDate().isAfter(previous)) {
                throw new AfriException("Instalment " + i.number() + " must fall due after " + previous, ResponseEnum.VALIDATION_ERROR);
            }
            previous = i.dueDate();
            if (anyNegative(i)) throw new AfriException("Instalment " + i.number() + " has a negative amount", ResponseEnum.VALIDATION_ERROR);
            if (i.principalPaid().compareTo(i.principalDue()) > 0 || i.interestPaid().compareTo(i.interestDue()) > 0
                    || i.feePaid().compareTo(i.feeDue()) > 0 || i.penaltyPaid().compareTo(i.penaltyDue()) > 0) {
                throw new AfriException("Instalment " + i.number() + " shows more paid than due", ResponseEnum.VALIDATION_ERROR);
            }
            principal = principal.add(i.principalDue());
            outstanding = outstanding.add(i.principalDue().subtract(i.principalPaid())).add(i.interestDue().subtract(i.interestPaid()))
                    .add(i.feeDue().subtract(i.feePaid())).add(i.penaltyDue().subtract(i.penaltyPaid()));
        }
        if (principal.compareTo(in.principal()) != 0) {
            throw new AfriException("The schedule's principal adds up to " + principal.toPlainString() + ", not " + in.principal().toPlainString(),
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (outstanding.signum() == 0) {
            throw new AfriException("The loan is fully repaid; only running loans are migrated", ResponseEnum.VALIDATION_ERROR);
        }
        return s;
    }

    private static Instalment zeroes(Instalment i) {
        return new Instalment(i.number(), i.dueDate(), z(i.principalDue()), z(i.interestDue()), z(i.feeDue()), z(i.penaltyDue()),
                z(i.principalPaid()), z(i.interestPaid()), z(i.feePaid()), z(i.penaltyPaid()));
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static boolean anyNegative(Instalment i) {
        return Stream.of(i.principalDue(), i.interestDue(), i.feeDue(), i.penaltyDue(), i.principalPaid(), i.interestPaid(), i.feePaid(),
                i.penaltyPaid()).anyMatch(x -> x.signum() < 0);
    }
}
