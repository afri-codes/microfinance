package tz.com.microfinace.reporting.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Management dashboard of an institution or one branch for a period (KPI set, BP section 15.5). Ratios are percentages;
 * collection rate and provision coverage are null when there is nothing to divide by.
 */
public record Dashboard(LocalDate from, LocalDate to, UUID branchId, String currency,
                        Portfolio portfolio, Flow disbursements, Collections collections, Origination origination, Savings savings,
                        BigDecimal digitalSharePercent, BigDecimal provisionCoveragePercent, BigDecimal portfolioYieldPercent,
                        List<Group> byProduct, List<Group> byBranch, List<Group> byOfficer) {

    /** Gross loan portfolio = outstanding principal of active loans; PAR n = principal of loans more than n days past due ÷ gross. */
    public record Portfolio(BigDecimal grossPortfolio, int activeLoans, int activeBorrowers, BigDecimal par1Percent, BigDecimal par30Percent,
                            BigDecimal par90Percent, BigDecimal par90Amount) {
    }

    public record Flow(int count, BigDecimal amount) {
    }

    /** Collection rate = repayments received in the period ÷ instalment amounts due in the period. */
    public record Collections(BigDecimal collected, BigDecimal due, BigDecimal collectionRatePercent, BigDecimal interestAndFeesCollected) {
    }

    /** Approval rate = approved ÷ decided applications; time to decision = median hours from submission to decision. */
    public record Origination(int decided, int approved, BigDecimal approvalRatePercent, BigDecimal medianHoursToDecision) {
    }

    public record Savings(int activeAccounts, int activeSavers, BigDecimal balances, Flow deposits, Flow withdrawals) {
    }

    /** One product, branch or officer: portfolio, borrowers, PAR 30 and the period's disbursements. */
    public record Group(UUID id, String name, BigDecimal grossPortfolio, int activeBorrowers, BigDecimal par30Percent, int disbursedCount,
                        BigDecimal disbursedAmount, BigDecimal savingsBalances) {
    }
}
