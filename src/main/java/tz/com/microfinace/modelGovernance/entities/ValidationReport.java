package tz.com.microfinace.modelGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An independent validation of a version (BP-62 step 3): discrimination (AUC, Gini) and stability (PSI) from a
 * back-test, approval rates by gender, age and region, explanation quality and the findings. For a scorecard the
 * system re-scores past applications with the version and measures it; for other models the validator supplies them.
 */
@Entity
@Table(name = "model_gov_validation_reports")
@Getter
@Setter
@NoArgsConstructor
public class ValidationReport extends BaseEntity<UUID> {
    public enum Outcome { PASS, PASS_WITH_FINDINGS, FAIL }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "version_id", nullable = false)
    private UUID versionId;
    @Column(name = "validator_id", nullable = false)
    private UUID validatorId;
    @Column(precision = 6, scale = 4)
    private BigDecimal auc;
    @Column(precision = 6, scale = 4)
    private BigDecimal gini;
    @Column(precision = 8, scale = 4)
    private BigDecimal psi;
    @Column(name = "sample_size", nullable = false)
    private int sampleSize;
    @Column(name = "outcome_sample", nullable = false)
    private int outcomeSample;
    @Column(nullable = false)
    private int defaults;
    /** Back-test detail: bands of the version against outcomes and against the scorecard that decided. */
    @Column(name = "back_test", columnDefinition = "text")
    private String backTest;
    /** Approval (recommendable band) rate by group and the ratio of lowest to highest per attribute. */
    @Column(columnDefinition = "text")
    private String fairness;
    @Column(name = "fairness_min_ratio", precision = 6, scale = 4)
    private BigDecimal fairnessMinRatio;
    @Column(name = "explanation_quality", length = 1000)
    private String explanationQuality;
    /** [{"severity":"HIGH","text":"..."}]: the system's and the validator's. */
    @Column(nullable = false, columnDefinition = "text")
    private String findings;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Outcome outcome;
    @Column(nullable = false, length = 2000)
    private String summary;
}
