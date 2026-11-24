package tz.com.microfinace.modelGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A model card in the registry (BP-62 step 1): purpose, risk tier, data sources, features and the population it is
 * meant for, with its owner and the monitoring thresholds (BR-39). A CREDIT_SCORECARD model governs the institution's
 * scorecard: once a version of it is champion, only that version scores applications.
 */
@Entity
@Table(name = "model_gov_models", uniqueConstraints = @UniqueConstraint(name = "uq_model_gov_models_code", columnNames = {"tenant_id", "code"}))
@Getter
@Setter
@NoArgsConstructor
public class GovernedModel extends BaseEntity<UUID> {
    public enum Type { CREDIT_SCORECARD, PD, LGD, FRAUD, AML, OTHER }

    public enum RiskTier { HIGH, MEDIUM, LOW }

    public enum Status { ACTIVE, RETIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    @Column(nullable = false, length = 1000)
    private String purpose;
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_tier", nullable = false, length = 10)
    private RiskTier riskTier;
    @Column(name = "data_sources", nullable = false, length = 1000)
    private String dataSources;
    @Column(nullable = false, length = 1000)
    private String features;
    @Column(name = "intended_population", nullable = false, length = 500)
    private String intendedPopulation;
    /** Protected attributes kept out of the features but used to test fairness (BP-62 step 2). */
    @Column(name = "protected_attributes", nullable = false, length = 200)
    private String protectedAttributes = "gender, age, region";
    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;

    // monitoring thresholds (BR-39)
    @Column(name = "psi_warn", nullable = false, precision = 6, scale = 4)
    private BigDecimal psiWarn = new BigDecimal("0.10");
    @Column(name = "psi_breach", nullable = false, precision = 6, scale = 4)
    private BigDecimal psiBreach = new BigDecimal("0.25");
    @Column(name = "gini_floor", nullable = false, precision = 6, scale = 4)
    private BigDecimal giniFloor = new BigDecimal("0.20");
    /** Lowest approval rate of a group over the highest (the four-fifths rule). */
    @Column(name = "fairness_floor", nullable = false, precision = 6, scale = 4)
    private BigDecimal fairnessFloor = new BigDecimal("0.80");
    /** Smallest sample a metric is judged on; below it the result is recorded but does not breach. */
    @Column(name = "min_sample", nullable = false)
    private int minSample = 30;
    /** Days a version runs in shadow or as challenger before it may become champion (high-risk models). */
    @Column(name = "min_shadow_days", nullable = false)
    private int minShadowDays = 14;
    /** A breach rolls back to the last approved version, or to rule-based scoring, without waiting for a person. */
    @Column(name = "auto_rollback", nullable = false)
    private boolean autoRollback = true;
    /** No champion (rolled back with nothing to fall back to, or retired): scoring is rule-based and a person decides. */
    @Column(name = "rule_based", nullable = false)
    private boolean ruleBased;
    /** Set once a version has been champion: from then on only governed versions score. */
    @Column(name = "governing", nullable = false)
    private boolean governing;
    @Column(name = "retired_at")
    private LocalDateTime retiredAt;
    @Column(name = "retire_reason", length = 500)
    private String retireReason;
}
