package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A scored alert from real-time monitoring (BP-61, DB aml_alerts), with the payment it holds, if any. */
@Entity
@Table(name = "aml_alerts", uniqueConstraints = @UniqueConstraint(name = "uq_aml_alerts_no", columnNames = {"tenant_id", "alert_no"}),
        indexes = {@Index(name = "ix_aml_alerts_status", columnList = "tenant_id, status"),
                @Index(name = "ix_aml_alerts_reference", columnList = "tenant_id, transaction_ref")})
@Getter
@Setter
@NoArgsConstructor
public class AmlAlert extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "alert_no", nullable = false, length = 30)
    private String alertNo;
    @Column(name = "transaction_ref", nullable = false, length = 200)
    private String transactionRef;
    @Column(name = "transaction_type", nullable = false, length = 40)
    private String transactionType;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** Account or loan number. */
    @Column(name = "account_ref", length = 40)
    private String accountRef;
    @Column(nullable = false)
    private boolean outbound;
    @Column(nullable = false, length = 20)
    private String channel;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "amount_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountBase;
    @Column(name = "counterparty_name", length = 200)
    private String counterpartyName;
    @Column(nullable = false)
    private int score;
    /** e.g. "LARGE_CASH,STRUCTURING". */
    @Column(name = "scenario_codes", nullable = false, length = 500)
    private String scenarioCodes;
    /** What triggered each scenario, for the reviewer. */
    @Column(nullable = false, length = 2000)
    private String evidence;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AmlOutcome outcome;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AlertStatus status = AlertStatus.OPEN;
    @Enumerated(EnumType.STRING)
    @Column(name = "hold_state", nullable = false, length = 20)
    private HoldState holdState = HoldState.NONE;
    /** Decision due by (held payments). */
    @Column(name = "due_at")
    private LocalDateTime dueAt;
    @Column(name = "rule_version", nullable = false)
    private int ruleVersion;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    @Column(name = "case_id")
    private UUID caseId;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_reason", length = 500)
    private String decisionReason;
}
