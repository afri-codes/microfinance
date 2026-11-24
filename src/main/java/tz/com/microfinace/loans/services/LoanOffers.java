package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * For the offer letter and e-signature (BP-21): the approved terms of an application, and its acceptance or decline once
 * the customer has signed or refused. Kept apart from the application service so the document package depends on loans
 * and not the other way round.
 */
@Component
@RequiredArgsConstructor
public class LoanOffers {
    private final LoanApplicationRepository applicationRepository;
    private final ProductCatalog productCatalog;
    private final tz.com.microfinace.loans.repositories.LoanRepository loanRepository;
    private final tz.com.microfinace.loans.repositories.LoanInstalmentRepository instalmentRepository;
    private final tz.com.microfinace.loans.repositories.LendingRulesRepository rulesRepository;
    private final LoanBook book;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DueDates dueDates;

    /** The approved terms, with the schedule as it would run if paid out on {@code disbursedOn}. */
    public record Terms(UUID applicationId, String applicationNo, UUID customerId, UUID branchId, ApplicationStatus status, LocalDate offerExpiresOn,
                        String currency, BigDecimal amount, BigDecimal rate, int tenure, String purpose, VersionResponse version,
                        ScheduleCalculator.Schedule schedule, BigDecimal refinancePayoff, String refinancesLoanNo, int coolingOffDays) {
        public Terms(UUID applicationId, String applicationNo, UUID customerId, UUID branchId, ApplicationStatus status, LocalDate offerExpiresOn,
                     String currency, BigDecimal amount, BigDecimal rate, int tenure, String purpose, VersionResponse version, ScheduleCalculator.Schedule schedule) {
            this(applicationId, applicationNo, customerId, branchId, status, offerExpiresOn, currency, amount, rate, tenure, purpose, version, schedule,
                    BigDecimal.ZERO, null, 0);
        }

        /** What the borrower actually receives: the net amount less what pays off the refinanced loan. */
        public BigDecimal netReceived() {
            return schedule.netDisbursed().subtract(refinancePayoff == null ? BigDecimal.ZERO : refinancePayoff);
        }
    }

    private record Payoff(BigDecimal total, String loanNo) {
    }

    @Transactional(readOnly = true)
    public Terms terms(UUID tenantId, UUID applicationId, LocalDate disbursedOn) {
        LoanApplication a = find(tenantId, applicationId);
        VersionResponse v = productCatalog.getVersion(tenantId, a.getProductVersionId());
        Payoff payoff = a.getRefinancesLoanId() == null ? new Payoff(BigDecimal.ZERO, null)
                : loanRepository.findByIdAndTenantId(a.getRefinancesLoanId(), tenantId).map(l -> new Payoff(book.payoff(l, instalmentRepository.findByLoanIdOrderByNumber(l.getId()),
                        productCatalog.getVersion(tenantId, l.getProductVersionId()), disbursedOn).quote().getTotal(), l.getLoanNo())).orElse(new Payoff(BigDecimal.ZERO, null));
        return new Terms(a.getId(), a.getApplicationNo(), a.getCustomerId(), a.getBranchId(), a.getStatus(), a.getOfferExpiresOn(), a.getCurrency(),
                a.getAmount(), a.getRate(), a.getTenure(), a.getPurpose(), v, LoanApplicationServiceImpl.schedule(a, v, disbursedOn, dueDates == null ? null : dueDates.of(tenantId)), payoff.total(), payoff.loanNo(),
                rulesRepository.findByTenantId(tenantId).map(r -> r.getCoolingOffDays()).orElse(0));
    }

    /** The signed offer accepts the approved application, unless the offer has expired (then the application expires). */
    @Transactional(noRollbackFor = AfriException.class)
    public void accept(UUID tenantId, UUID applicationId) {
        LoanApplication a = find(tenantId, applicationId);
        if (a.getStatus() != ApplicationStatus.APPROVED) {
            throw new AfriException("The application is " + a.getStatus() + ", not APPROVED", ResponseEnum.VALIDATION_ERROR);
        }
        if (LocalDate.now().isAfter(a.getOfferExpiresOn())) {
            a.setStatus(ApplicationStatus.EXPIRED);
            applicationRepository.save(a);
            throw new AfriException("The offer expired on " + a.getOfferExpiresOn(), ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.ACCEPTED);
        a.setAcceptedAt(LocalDateTime.now());
        applicationRepository.save(a);
    }

    /** The customer declined the offer: the application is cancelled with the reason. */
    @Transactional
    public void decline(UUID tenantId, UUID applicationId, String reason) {
        LoanApplication a = find(tenantId, applicationId);
        if (a.getStatus() != ApplicationStatus.APPROVED) {
            throw new AfriException("The application is " + a.getStatus() + ", not APPROVED", ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(ApplicationStatus.CANCELLED);
        a.setDecisionComment("Offer declined by the customer: " + reason.trim());
        applicationRepository.save(a);
    }

    private LoanApplication find(UUID tenantId, UUID applicationId) {
        return applicationRepository.findById(applicationId).filter(a -> a.getTenantId().equals(tenantId))
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
    }
}
