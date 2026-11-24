package tz.com.microfinace.compliance.services;

import tz.com.microfinace.compliance.entities.AmlEvent;
import tz.com.microfinace.compliance.entities.AmlOutcome;
import tz.com.microfinace.compliance.entities.AmlSettings;
import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * The AML scenarios (BP-38 step 1, BP-61 step 2, BR-38), without storage. Each triggered scenario adds to the score
 * (at most 100); sanctions decide on their own. Amounts are in the base currency.
 */
public final class AmlRules {
    static final int TRANSPARENCY_GAPS = 50, LARGE_CASH = 40, STRUCTURING = 60, VELOCITY = 30, RAPID_IN_OUT = 50, DORMANT = 40, EARLY_REPAYMENT = 40,
            HIGH_RISK = 20, MONITORED = 20, POTENTIAL_MATCH = 60, PAYEE_MATCH = 60;

    private AmlRules() {
    }

    /** history: the customer's earlier monitored transactions of the last 7 days (blocked ones excluded). */
    public record Input(TransactionMonitor.Check check, BigDecimal amountBase, List<AmlEvent> history, LocalDateTime now, AmlSettings settings,
                        CustomerRiskDirectory.CustomerRisk risk, boolean enhancedMonitoring, List<CustomerRiskDirectory.NameHit> payeeHits) {
    }

    public record Result(int score, List<String> scenarios, List<String> evidence, AmlOutcome outcome) {
    }

    public static Result evaluate(Input in) {
        TransactionMonitor.Check c = in.check();
        AmlSettings s = in.settings();
        BigDecimal amount = in.amountBase();
        List<String> scenarios = new ArrayList<>(), evidence = new ArrayList<>();
        int score = 0;
        boolean cash = "CASH".equals(c.channel());

        if (cash && amount.compareTo(s.getCashThreshold()) >= 0) {
            score += add(scenarios, evidence, "LARGE_CASH", LARGE_CASH, "cash " + plain(amount) + " at or above " + plain(s.getCashThreshold()));
        }
        BigDecimal floor = s.getCashThreshold().multiply(BigDecimal.valueOf(s.getStructuringFloorPercent())).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        if (cash && !c.outbound() && amount.compareTo(floor) >= 0 && amount.compareTo(s.getCashThreshold()) < 0) {
            List<AmlEvent> near = in.history().stream().filter(e -> !e.isOutbound() && "CASH".equals(e.getChannel())
                    && e.getAmountBase().compareTo(floor) >= 0 && e.getAmountBase().compareTo(s.getCashThreshold()) < 0).toList();
            BigDecimal total = near.stream().map(AmlEvent::getAmountBase).reduce(amount, BigDecimal::add);
            if (near.size() + 1 >= s.getStructuringCount() && total.compareTo(s.getCashThreshold()) >= 0) {
                score += add(scenarios, evidence, "STRUCTURING", STRUCTURING, (near.size() + 1) + " cash deposits just below the threshold in 7 days, "
                        + plain(total) + " in all");
            }
        }
        long lastDay = in.history().stream().filter(e -> e.getOccurredAt().isAfter(in.now().minusHours(24))).count() + 1;
        if (lastDay > s.getVelocityCount()) {
            score += add(scenarios, evidence, "VELOCITY", VELOCITY, lastDay + " transactions in 24 hours (more than " + s.getVelocityCount() + ")");
        }
        if (c.outbound() && amount.compareTo(s.getRapidMinimum()) >= 0) {
            BigDecimal in48 = in.history().stream().filter(e -> !e.isOutbound() && e.getOccurredAt().isAfter(in.now().minusHours(48)))
                    .map(AmlEvent::getAmountBase).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (in48.compareTo(s.getRapidMinimum()) >= 0 && amount.multiply(BigDecimal.valueOf(100)).compareTo(in48.multiply(BigDecimal.valueOf(80))) >= 0) {
                score += add(scenarios, evidence, "RAPID_IN_OUT", RAPID_IN_OUT, plain(amount) + " out within 48 hours of " + plain(in48) + " in");
            }
        }
        LocalDate today = in.now().toLocalDate();
        if (c.lastActivity() != null && c.lastActivity().isBefore(today.minusDays(s.getDormantDays())) && amount.compareTo(s.getDormantMinimum()) >= 0) {
            score += add(scenarios, evidence, "DORMANT_REACTIVATION", DORMANT, "no activity since " + c.lastActivity() + ", now " + plain(amount));
        }
        if (c.hints() != null && c.hints().contains("R16_GAPS")) { // BP-59: a sender keeps leaving out originator data
            score += add(scenarios, evidence, "PAYMENT_TRANSPARENCY_GAPS", TRANSPARENCY_GAPS, "remittances from " + c.counterpartyName()
                    + " repeatedly arrive without complete originator or beneficiary data (FATF R.16)");
        }
        if (c.hints() != null && c.hints().contains("EARLY_REPAYMENT")) {
            score += add(scenarios, evidence, "EARLY_REPAYMENT", EARLY_REPAYMENT, "large early repayment of " + plain(amount) + " by " + c.channel());
        }
        boolean scenario = !scenarios.isEmpty();
        CustomerRiskDirectory.CustomerRisk risk = in.risk();
        if (scenario && risk != null && (risk.risk() == RiskLevel.HIGH || risk.pep())) {
            score += add(scenarios, evidence, "HIGH_RISK_CUSTOMER", HIGH_RISK, risk.pep() ? "politically exposed person" : "high-risk customer");
        }
        if (scenario && in.enhancedMonitoring()) {
            score += add(scenarios, evidence, "ENHANCED_MONITORING", MONITORED, "customer under enhanced monitoring after a case");
        }
        AmlOutcome forced = null;
        if (risk != null && risk.confirmedSanctioned()) {
            score += add(scenarios, evidence, "SANCTIONS_CONFIRMED", 100, "confirmed sanctions or blacklist match");
            forced = AmlOutcome.BLOCK;
        } else if (risk != null && risk.potentialMatch()) {
            score += add(scenarios, evidence, "SANCTIONS_POTENTIAL", POTENTIAL_MATCH, "unresolved screening match on the customer");
            forced = AmlOutcome.HOLD;
        }
        List<CustomerRiskDirectory.NameHit> payee = in.payeeHits() == null ? List.of() : in.payeeHits();
        if (!payee.isEmpty()) {
            CustomerRiskDirectory.NameHit h = payee.get(0);
            score += add(scenarios, evidence, "COUNTERPARTY_MATCH", PAYEE_MATCH, "counterparty \"" + c.counterpartyName() + "\" resembles " + h.matchedName()
                    + " on " + h.listName() + " (" + h.category() + ", " + h.score() + ")");
            if (forced == null && h.category() != ListCategory.PEP) forced = AmlOutcome.HOLD;
        }
        score = Math.min(100, score);
        AmlOutcome outcome = score >= s.getBlockScore() ? AmlOutcome.BLOCK : score >= s.getHoldScore() ? AmlOutcome.HOLD
                : score >= s.getAlertScore() ? AmlOutcome.ALERT : AmlOutcome.ALLOW;
        if (forced != null && forced.compareTo(outcome) > 0) outcome = forced;
        // money already received is not held or refused: it is reported
        if (!c.outbound() && outcome.compareTo(AmlOutcome.ALERT) > 0) outcome = AmlOutcome.ALERT;
        return new Result(score, scenarios, evidence, outcome);
    }

    private static int add(List<String> scenarios, List<String> evidence, String code, int points, String why) {
        scenarios.add(code);
        evidence.add(code + ": " + why);
        return points;
    }

    private static String plain(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
