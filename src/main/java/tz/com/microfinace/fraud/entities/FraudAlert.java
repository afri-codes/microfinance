package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A fraud signal (BP-39): the rule that fired, on whom, how strongly, with its evidence. A risk officer dismisses it (a
 * false positive, counted for rule tuning) or escalates it to a case.
 */
@Entity
@Table(name = "fraud_alerts", uniqueConstraints = @UniqueConstraint(name = "uq_fraud_alerts_dedupe", columnNames = {"tenant_id", "dedupe_key"}),
        indexes = @Index(name = "ix_fraud_alerts_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class FraudAlert extends BaseEntity<UUID> {
    public enum Type { IDENTITY, GHOST_LOAN, COLLECTION, PAYMENT, ADMIN_ABUSE, RING }

    public enum Subject { CUSTOMER, APPLICATION, OFFICER, USER, PAYMENT, GROUP_OF_CUSTOMERS }

    public enum Status { OPEN, DISMISSED, ESCALATED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "alert_no", nullable = false, length = 30)
    private String alertNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    @Column(name = "rule_code", nullable = false, length = 40)
    private String ruleCode;
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 30)
    private Subject subjectType;
    /** The customer, application, user ... (for a group: its first member). */
    @Column(name = "subject_id")
    private UUID subjectId;
    @Column(name = "subject_label", length = 200)
    private String subjectLabel;
    @Column(nullable = false)
    private int score;
    @Column(nullable = false, length = 1000)
    private String summary;
    @Column(columnDefinition = "text")
    private String evidence;
    /** Same signal on the same subject in the same window is one alert. */
    @Column(name = "dedupe_key", nullable = false, length = 200)
    private String dedupeKey;
    @Column(nullable = false)
    private int occurrences = 1;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "case_id")
    private UUID caseId;
    @Column(name = "triaged_by")
    private UUID triagedBy;
    @Column(name = "triaged_at")
    private LocalDateTime triagedAt;
    @Column(name = "triage_reason", length = 1000)
    private String triageReason;
}
