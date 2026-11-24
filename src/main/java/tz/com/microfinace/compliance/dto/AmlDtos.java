package tz.com.microfinace.compliance.dto;

import tz.com.microfinace.compliance.entities.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Requests and views of AML monitoring (BP-38, BP-61, W-70). Amounts are in the base currency unless a currency is given. */
public final class AmlDtos {
    private AmlDtos() {
    }

    /** BR-23 / BR-38 scenario thresholds. */
    public record Settings(BigDecimal cashThreshold, int structuringFloorPercent, int structuringCount, int velocityCount, BigDecimal rapidMinimum,
                           int dormantDays, BigDecimal dormantMinimum, int alertScore, int holdScore, int blockScore, int holdSlaMinutes,
                           String fiuEntityId) {
        public static Settings of(AmlSettings s) {
            return new Settings(s.getCashThreshold(), s.getStructuringFloorPercent(), s.getStructuringCount(), s.getVelocityCount(), s.getRapidMinimum(),
                    s.getDormantDays(), s.getDormantMinimum(), s.getAlertScore(), s.getHoldScore(), s.getBlockScore(), s.getHoldSlaMinutes(), s.getFiuEntityId());
        }
    }

    public record SettingsView(int ruleVersion, Settings current, Settings pending, UUID pendingBy, LocalDateTime pendingAt) {
    }

    public enum Action { CLEAR, ESCALATE, RELEASE, BLOCK }

    /** CLEAR (false positive), ESCALATE (to a case), RELEASE or BLOCK a held payment; always with a reason. */
    public record DecisionRequest(Action action, String reason) {
    }

    public record AlertView(AmlAlert alert, boolean overdue, List<AmlEvent> recentTransactions, String caseNo) {
    }

    public record NoteRequest(String note) {
    }

    public record ClosureRequest(CaseOutcome outcome, String reason) {
    }

    public record StrRequest(String reason, String actionTaken) {
    }

    public record SubmittedRequest(String fiuReference) {
    }

    /** W-70 case workspace: the customer's risk, the alerts, the pattern (transactions of the last 90 days) and the STRs. */
    public record CaseView(AmlCase amlCase, String customerNo, String customerName, String riskLevel, boolean pep, List<AmlAlert> alerts,
                           List<AmlEvent> transactions, List<StrSummary> reports) {
    }

    public record StrSummary(UUID id, String reportNo, StrStatus status, String fiuReference, LocalDateTime createdAt, LocalDateTime submittedAt) {
        public static StrSummary of(StrReport r) {
            return new StrSummary(r.getId(), r.getReportNo(), r.getStatus(), r.getFiuReference(), r.getCreatedAt(), r.getSubmittedAt());
        }
    }

    /** BP-61 KPIs over a period. */
    public record Kpis(int days, long transactions, long alerts, BigDecimal alertsPer1000, long decided, long falsePositives,
                       BigDecimal falsePositivePercent, long heldOpen, long heldOverdue, BigDecimal averageHoldDecisionMinutes, long strsFiled) {
    }
}
