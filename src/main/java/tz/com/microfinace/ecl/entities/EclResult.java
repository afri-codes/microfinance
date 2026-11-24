package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.audit.entities.NotAudited;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One loan in a run (DB ecl_results): its stage and why, and PD x LGD x EAD weighted across the scenarios. pd is over
 * the stage's horizon (12 months, or the remaining life), pd12 the 12-month PD kept for back-testing (BP-62).
 */
@Entity
@NotAudited // derived figures, many per run; the run itself is audited
@Table(name = "ecl_results", indexes = {@Index(name = "ix_ecl_results_run", columnList = "run_id, stage"),
        @Index(name = "ix_ecl_results_loan", columnList = "loan_id")})
@Getter
@Setter
@NoArgsConstructor
public class EclResult extends BaseEntity<UUID> {
    @Column(name = "run_id", nullable = false)
    private UUID runId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false)
    private int dpd;
    @Column(nullable = false)
    private int stage;
    /** Stage in the previous approved run; null for a loan new since then. */
    @Column(name = "previous_stage")
    private Integer previousStage;
    @Column(name = "stage_reason", nullable = false, length = 200)
    private String stageReason;
    @Column(name = "horizon_months", nullable = false)
    private int horizonMonths;
    /** Exposure at default in the base currency: principal and interest receivable. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal ead;
    @Column(nullable = false, precision = 12, scale = 8)
    private BigDecimal pd;
    @Column(name = "pd12", nullable = false, precision = 12, scale = 8)
    private BigDecimal pd12;
    @Column(nullable = false, precision = 12, scale = 8)
    private BigDecimal lgd;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal ecl;
}
