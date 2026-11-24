package tz.com.microfinace.riskScoring.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One scoring of an application (DB assessments, BP-18 step 6, BP-63): the inputs, the scorecard version, score,
 * band, affordability, collateral cover, the reason codes and the decision with the rule that made it.
 */
@Entity
@Table(name = "assessments", indexes = {@Index(name = "ix_assessments_application", columnList = "application_id, created_at"),
        @Index(name = "ix_assessments_tenant", columnList = "tenant_id, created_at")})
@Getter
@Setter
@NoArgsConstructor
public class Assessment extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "application_no", nullable = false, length = 30)
    private String applicationNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** 0 = the built-in default scorecard. */
    @Column(name = "scorecard_version", nullable = false)
    private int scorecardVersion;
    @Column(nullable = false, columnDefinition = "text")
    private String inputs;
    @Column(nullable = false)
    private int score;
    @Column(nullable = false, length = 1)
    private String band;
    /** Debt service to income, %. */
    @Column(precision = 9, scale = 2)
    private BigDecimal dti;
    @Column(name = "affordability_max_instalment", precision = 19, scale = 2)
    private BigDecimal affordabilityMaxInstalment;
    @Column(name = "affordability_max", precision = 19, scale = 2)
    private BigDecimal affordabilityMax;
    @Column(name = "coverage_ratio", precision = 9, scale = 2)
    private BigDecimal coverageRatio;
    /** Points per characteristic and the reason codes, JSON. */
    @Column(name = "reason_codes", nullable = false, columnDefinition = "text")
    private String reasonCodes;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private tz.com.microfinace.loans.services.ApplicationScoring.Decision decision;
    /** Why: the band rule, or the edge-case rule that sent it to a person. */
    @Column(name = "decision_rule", nullable = false, length = 300)
    private String decisionRule;
    /** The person's final decision: APPROVED or REJECTED, and whether it went against the system. */
    @Column(name = "human_decision", length = 20)
    private String humanDecision;
    @Column(nullable = false)
    private boolean overridden;
    @Column(name = "override_reason", length = 500)
    private String overrideReason;
    @Column(name = "decided_by")
    private UUID decidedBy;
    /** Shadow and challenger scorecards' score and band on the same inputs ({"v4":{"score":612,"band":"B"}}), BP-62. */
    @Column(name = "shadow_scores", columnDefinition = "text")
    private String shadowScores;
}
