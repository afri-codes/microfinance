package tz.com.microfinace.modelGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A monitoring result of a deployed version on a day (BP-62 step 6): population stability daily, performance monthly
 * and fairness quarterly (or whenever run by hand), with the thresholds it breached.
 */
@Entity
@Table(name = "model_gov_metrics", uniqueConstraints = @UniqueConstraint(name = "uq_model_gov_metrics", columnNames = {"version_id", "metric_date"}))
@Getter
@Setter
@NoArgsConstructor
public class ModelMetric extends BaseEntity<UUID> {
    public enum Status { OK, WARN, BREACH, INSUFFICIENT_DATA }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "model_id", nullable = false)
    private UUID modelId;
    @Column(name = "version_id", nullable = false)
    private UUID versionId;
    @Column(name = "metric_date", nullable = false)
    private LocalDate metricDate;
    @Column(precision = 8, scale = 4)
    private BigDecimal psi;
    @Column(name = "psi_sample", nullable = false)
    private int psiSample;
    @Column(precision = 6, scale = 4)
    private BigDecimal gini;
    @Column(name = "gini_sample", nullable = false)
    private int giniSample;
    @Column(name = "approval_rate_by_group", columnDefinition = "text")
    private String approvalRateByGroup;
    @Column(name = "fairness_min_ratio", precision = 6, scale = 4)
    private BigDecimal fairnessMinRatio;
    @Column(name = "override_rate", precision = 6, scale = 2)
    private BigDecimal overrideRate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(length = 1000)
    private String breaches;
}
