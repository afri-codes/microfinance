package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Credit scoring of an application (BP-18, BP-63), implemented by the riskScoring package. Loans gathers the facts it
 * holds; scoring adds the bureau and KYC view, scores with the approved scorecard and explains the result.
 */
public interface ApplicationScoring {

    /** AUTO_APPROVE: the system recommends (the analyst step is skipped; a person still approves). */
    enum Decision { AUTO_APPROVE, REVIEW, AUTO_REJECT }

    /**
     * @param monthlyInstalment the new loan's instalment, a month
     * @param worstDpdHere      worst days past due on the customer's loans here, null for a first loan
     * @param burden            the debt-burden check (bureau or declared figures)
     */
    record Input(UUID tenantId, UUID applicationId, String applicationNo, UUID customerId, UUID productId, BigDecimal amount, String currency,
                 BigDecimal rate, int tenure, int periodsPerYear, BigDecimal monthlyInstalment, BigDecimal monthlyIncome, BigDecimal monthlyExpenses,
                 BigDecimal declaredOtherDebt, int loanCycle, int repaidLoans, Integer worstDpdHere, BigDecimal savingsBalance,
                 BigDecimal collateralForcedSaleValue, int guarantorsAccepted, BigDecimal productMaxAmount, BigDecimal maxInstalmentToIncomePercent,
                 BigDecimal maxDebtServicePercent, DebtBurden.Result burden) {
    }

    /** reasons: plain-language reason texts for staff (the customer gets them in their language). */
    record Outcome(UUID assessmentId, int score, String band, Decision decision, String decisionRule, List<String> reasons, BigDecimal maxAffordableAmount) {
    }

    Outcome assess(Input input, UUID actorId);

    /**
     * A person's final decision on a scored application. Against the system's (approving what it would decline, or
     * declining what it recommended) it is an override: it needs a reason and is counted.
     */
    void humanDecision(UUID tenantId, UUID applicationId, boolean approved, String reason, UUID actorId);
}
