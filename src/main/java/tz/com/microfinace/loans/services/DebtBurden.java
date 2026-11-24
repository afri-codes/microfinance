package tz.com.microfinace.loans.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.entities.EnquiryStatus;
import tz.com.microfinace.integration.services.BureauService;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.DebtBurdenSettingsRepository;
import tz.com.microfinace.loans.repositories.DebtCheckRepository;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Over-indebtedness check (BP-64 steps 1-2, FR-LON-03): the customer's monthly debt service with this institution, with
 * other lenders (credit bureau, or what the customer declared when no report can be had) and the new loan, against
 * monthly income and the institution's limits.
 */
@Component
@RequiredArgsConstructor
public class DebtBurden {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    static final DebtBurdenSettings DEFAULTS = new DebtBurdenSettings();

    private final DebtBurdenSettingsRepository settingsRepository;
    private final DebtCheckRepository checkRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final BureauService bureauService;

    /** source: BUREAU or DECLARED; lenders null when unknown (no bureau report). */
    public record Result(BigDecimal monthlyIncome, BigDecimal ownMonthly, BigDecimal otherMonthly, BigDecimal newMonthly, BigDecimal debtServicePercent,
                         Integer lenders, String source, UUID enquiryId, String bureauStatus, List<String> reasons, Integer bureauWorstDpd) {
        public boolean stopped() {
            return !reasons.isEmpty();
        }
    }

    public DebtBurdenSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElse(DEFAULTS);
    }

    /**
     * @param enquire ask the bureau when no recent report is on file (submission and approval); a preview only uses
     *                what is on file, as each enquiry costs money and shows on the customer's credit file
     */
    public Result assess(LoanApplication a, boolean enquire, UUID actorId) {
        DebtBurdenSettings s = settings(a.getTenantId());
        String ccy = a.getCurrency();
        BigDecimal own = BigDecimal.ZERO;
        for (Loan l : loanRepository.findByTenantIdAndCustomerIdAndStatus(a.getTenantId(), a.getCustomerId(), LoanStatus.ACTIVE)) {
            if (l.getId().equals(a.getRefinancesLoanId())) continue; // a top-up replaces it
            Optional<LoanInstalment> next = instalmentRepository.findByLoanIdOrderByNumber(l.getId()).stream()
                    .filter(i -> i.totalOutstanding().signum() > 0).findFirst();
            if (next.isEmpty()) continue;
            LoanInstalment i = next.get();
            own = own.add(monthly(i.getPrincipalDue().add(i.getInterestDue()).add(i.getFeeDue()), l.getFrequency().periodsPerYear()));
        }
        BigDecimal fresh = a.getInstalmentAmount() == null ? BigDecimal.ZERO : monthly(a.getInstalmentAmount(), a.getFrequency().periodsPerYear());
        BigDecimal declared = Optional.ofNullable(a.getOtherDebtInstalments()).orElse(BigDecimal.ZERO);

        BureauEnquiry report = enquire ? bureauService.report(a.getTenantId(), a.getCustomerId(), a.getId(), s.getBureauMaxAgeDays(), actorId)
                : bureauService.recent(a.getTenantId(), a.getCustomerId(), s.getBureauMaxAgeDays()).orElse(null);
        List<String> reasons = new ArrayList<>();
        BigDecimal other;
        Integer lenders = null;
        String source;
        if (report != null && report.getStatus() == EnquiryStatus.OK) {
            // the higher of what the bureau reports and what the customer declared: informal debts are not at the bureau
            other = report.getOtherMonthly().max(declared);
            lenders = report.getOtherLenders() + 1; // with this institution
            source = "BUREAU";
            if (s.getMaxOtherLenderDpd() != null && report.getWorstDpd() > s.getMaxOtherLenderDpd()) {
                reasons.add("the credit bureau reports arrears of " + report.getWorstDpd() + " days (limit " + s.getMaxOtherLenderDpd() + ")");
            }
        } else {
            other = declared;
            source = "DECLARED";
            if (s.isBureauRequired() && enquire) {
                reasons.add("a credit bureau report is required: " + (report == null ? "none on file" : report.getError()));
            }
        }
        BigDecimal income = a.getMonthlyIncome();
        BigDecimal total = own.add(other).add(fresh);
        BigDecimal dsti = income == null || income.signum() <= 0 ? null : total.multiply(HUNDRED).divide(income, 2, RoundingMode.HALF_UP);
        if (dsti != null && dsti.compareTo(s.getMaxDebtServicePercent()) > 0) {
            reasons.add("debt service would be " + dsti.toPlainString() + "% of income (limit " + s.getMaxDebtServicePercent().stripTrailingZeros().toPlainString()
                    + "%): " + plain(own, ccy) + " here, " + plain(other, ccy) + " with other lenders, " + plain(fresh, ccy) + " for this loan, a month");
        }
        if (lenders != null && lenders > s.getMaxConcurrentLenders()) {
            reasons.add("the customer would have " + lenders + " lenders at once (limit " + s.getMaxConcurrentLenders() + ")");
        }
        return new Result(income, round(own), round(other), round(fresh), dsti, lenders, source, report == null ? null : report.getId(),
                report == null ? null : report.getStatus().name(), reasons,
                report != null && report.getStatus() == EnquiryStatus.OK ? report.getWorstDpd() : null);
    }

    /** Kept for the client protection indicators (BP-66), also when the stop rolls the request back. */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void record(LoanApplication a, Result r, String stage, UUID actorId) {
        DebtCheck c = new DebtCheck();
        c.setTenantId(a.getTenantId());
        c.setApplicationId(a.getId());
        c.setCustomerId(a.getCustomerId());
        c.setStage(stage);
        c.setMonthlyIncome(r.monthlyIncome());
        c.setOwnMonthly(r.ownMonthly());
        c.setOtherMonthly(r.otherMonthly());
        c.setNewMonthly(r.newMonthly());
        c.setDebtServicePercent(r.debtServicePercent());
        c.setLenders(r.lenders());
        c.setOtherDebtSource(r.source());
        c.setEnquiryId(r.enquiryId());
        c.setStopped(r.stopped());
        String reasons = String.join("; ", r.reasons());
        c.setReasons(reasons.isEmpty() ? null : reasons.length() > 1000 ? reasons.substring(0, 997) + "..." : reasons);
        c.setCreatedBy(actorId);
        checkRepository.save(c);
    }

    private static BigDecimal monthly(BigDecimal perPeriod, int periodsPerYear) {
        return perPeriod.multiply(BigDecimal.valueOf(periodsPerYear)).divide(BigDecimal.valueOf(12), MathContext.DECIMAL64);
    }

    private static BigDecimal round(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String plain(BigDecimal v, String ccy) {
        return ccy + " " + v.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }
}
