package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A fraud investigation (BP-39): opened from alerts (or at a frozen payout), evidence gathered from the audit trail and
 * devices, actions taken, then closed by someone other than who opened it with the outcome, the root cause and the rule
 * tuning. While open with a freeze, payouts to its customers stop.
 */
@Entity
@Table(name = "fraud_cases", uniqueConstraints = @UniqueConstraint(name = "uq_fraud_cases_no", columnNames = {"tenant_id", "case_no"}),
        indexes = @Index(name = "ix_fraud_cases_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class FraudCase extends BaseEntity<UUID> {
    public enum Status { OPEN, INVESTIGATING, ACTIONED, CLOSED }

    public enum Outcome { CONFIRMED_FRAUD, NOT_FRAUD, INCONCLUSIVE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "case_no", nullable = false, length = 30)
    private String caseNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FraudAlert.Type type;
    @Column(nullable = false, length = 300)
    private String title;
    /** [{"type":"CUSTOMER","id":"..","label":".."}] */
    @Column(nullable = false, columnDefinition = "text")
    private String subjects;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    @Column(name = "opened_by")
    private UUID openedBy;
    /** Payouts to the case's customers are refused while it is open. */
    @Column(name = "freeze_disbursements", nullable = false)
    private boolean freezeDisbursements;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Outcome outcome;
    @Column(name = "root_cause", length = 1000)
    private String rootCause;
    @Column(name = "rule_tuning", length = 1000)
    private String ruleTuning;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
}
