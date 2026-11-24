package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.entities.LendingRules;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.repositories.LendingRulesRepository;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

/**
 * Top-ups (BP-25): a new loan that pays off an existing one at disbursement. Only for a loan repaid on time and far
 * enough along; the new application then goes through the normal approval, with its debt-burden check counting the
 * new instalment instead of the old.
 */
@Service
@RequiredArgsConstructor
public class TopUpService {
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanApplicationRepository applicationRepository;
    private final LendingRulesRepository rulesRepository;
    private final LoanApplicationService applicationService;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    private final tz.com.microfinace.loans.repositories.TopUpOfferRepository offerRepository;
    private final tz.com.microfinace.loans.repositories.LoanRestructureRepository restructureRepository;

    public record Eligibility(UUID loanId, String loanNo, boolean eligible, List<String> reasons, BigDecimal repaidPercent, BigDecimal payoffToday) {
    }

    @Transactional(readOnly = true)
    public Eligibility eligibility(UUID loanId, AuthContext ctx) {
        return eligibility(find(loanId, ctx));
    }

    public Eligibility eligibility(Loan loan) {
        LendingRules rules = rulesRepository.findByTenantId(loan.getTenantId()).orElseGet(LendingRules::new);
        List<String> reasons = new ArrayList<>();
        if (loan.getStatus() != LoanStatus.ACTIVE) reasons.add("the loan is " + loan.getStatus());
        if (LoanBook.islamic(productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId())) != null) {
            reasons.add("an Islamic financing cannot be refinanced into a new debt (BP-67)");
        }
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        BigDecimal principal = schedule.stream().map(LoanInstalment::getPrincipalDue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal repaid = schedule.stream().map(LoanInstalment::getPrincipalPaid).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal percent = principal.signum() == 0 ? BigDecimal.ZERO : repaid.multiply(BigDecimal.valueOf(100)).divide(principal, 2, RoundingMode.HALF_UP);
        if (percent.compareTo(rules.getTopUpMinRepaidPercent()) < 0) {
            reasons.add(percent.stripTrailingZeros().toPlainString() + "% of the principal is repaid; a top-up needs " + rules.getTopUpMinRepaidPercent().stripTrailingZeros().toPlainString() + "%");
        }
        int maxLate = rules.getTopUpMaxLateDays();
        if (loan.getDpd() > maxLate) reasons.add("the loan is " + loan.getDpd() + " days in arrears");
        long worst = schedule.stream().filter(i -> i.getPaidOn() != null)
                .mapToLong(i -> ChronoUnit.DAYS.between(i.getDueDate(), i.getPaidOn())).max().orElse(0);
        if (worst > maxLate) reasons.add("an instalment was paid " + worst + " days late (at most " + maxLate + " allowed)");
        if (Boolean.TRUE.equals(loan.getRestructured()) && loan.getClassificationFloorDpd() != null) {
            reasons.add("the loan is restructured and not yet cured; a top-up would roll the arrears into new money");
        }
        if (restructureRepository.existsByTenantIdAndLoanIdAndStatusAndRegulatoryReliefTrueAndAppliedOnAfter(loan.getTenantId(), loan.getId(),
                tz.com.microfinace.loans.entities.LoanRestructure.Status.APPLIED, LocalDate.now().minusMonths(12))) {
            reasons.add("the loan had a relief moratorium in the last 12 months; its repayment record is not yet shown");
        }
        if (applicationRepository.existsByTenantIdAndRefinancesLoanIdAndStatusIn(loan.getTenantId(), loan.getId(), LoanApplicationServiceImpl.OPEN)) {
            reasons.add("a top-up of this loan is already open");
        }
        BigDecimal payoff = loan.getStatus() != LoanStatus.ACTIVE ? null
                : book.payoff(loan, schedule, productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId()), LocalDate.now()).quote().getTotal();
        return new Eligibility(loan.getId(), loan.getLoanNo(), reasons.isEmpty(), reasons, percent, payoff);
    }

    /** Drafts the top-up application; the customer is the borrower of the loan it refinances. */
    @Transactional
    public ApplicationResponse create(UUID loanId, ApplicationRequest r, AuthContext ctx) {
        Loan loan = find(loanId, ctx);
        Eligibility e = eligibility(loan);
        if (!e.eligible()) throw new AfriException("Loan " + loan.getLoanNo() + " cannot be topped up: " + String.join("; ", e.reasons()), ResponseEnum.VALIDATION_ERROR);
        if (r.getCustomerId() != null && !r.getCustomerId().equals(loan.getCustomerId())) {
            throw new AfriException("A top-up is for the borrower of the loan it refinances", ResponseEnum.VALIDATION_ERROR);
        }
        r.setCustomerId(loan.getCustomerId());
        ApplicationResponse created = applicationService.create(r, ctx);
        LoanApplication a = applicationRepository.findById(created.getId()).orElseThrow();
        if (!a.getCurrency().equals(loan.getCurrency())) {
            throw new AfriException("The top-up must be in " + loan.getCurrency() + ", the currency of the loan it refinances", ResponseEnum.VALIDATION_ERROR);
        }
        if (a.getAmount().compareTo(e.payoffToday()) <= 0) {
            throw new AfriException("The top-up must be more than today's payoff of " + loan.getLoanNo() + " (" + e.payoffToday().toPlainString() + ")",
                    ResponseEnum.VALIDATION_ERROR);
        }
        a.setRefinancesLoanId(loan.getId());
        applicationRepository.save(a);
        // a pre-approved offer from a campaign is taken (BP-25 step 2)
        offerRepository.findFirstByTenantIdAndLoanIdAndStatusAndExpiresOnGreaterThanEqual(loan.getTenantId(), loan.getId(),
                tz.com.microfinace.loans.entities.TopUpOffer.Status.SENT, LocalDate.now()).ifPresent(o -> {
            o.setStatus(tz.com.microfinace.loans.entities.TopUpOffer.Status.TAKEN);
            o.setApplicationId(a.getId());
            offerRepository.save(o);
        });
        created.setRefinancesLoanId(loan.getId());
        return created;
    }

    private Loan find(UUID loanId, AuthContext ctx) {
        return loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
    }
}
