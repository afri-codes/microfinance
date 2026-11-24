package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One IFRS 9 expected credit loss run (BP-54, DB ecl_runs): every active loan staged and measured as of a date, with
 * the parameters and scenarios used. Amounts are in the base currency. Approval posts the allowance movement to the
 * IFRS book.
 */
@Entity
@Table(name = "ecl_runs", uniqueConstraints = @UniqueConstraint(name = "uq_ecl_runs_no", columnNames = {"tenant_id", "run_no"}),
        indexes = @Index(name = "ix_ecl_runs_tenant", columnList = "tenant_id, as_of"))
@Getter
@Setter
@NoArgsConstructor
public class EclRun extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "run_no", nullable = false, length = 30)
    private String runNo;
    @Column(name = "as_of", nullable = false)
    private LocalDate asOf;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EclRunStatus status;
    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;
    @Column(nullable = false)
    private int loans;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal ead = BigDecimal.ZERO;
    @Column(name = "modelled_ecl", nullable = false, precision = 19, scale = 2)
    private BigDecimal modelledEcl = BigDecimal.ZERO;
    @Column(name = "overlay_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal overlayTotal = BigDecimal.ZERO;
    /** The run the movement is measured from: the last approved one. */
    @Column(name = "previous_run_id")
    private UUID previousRunId;
    /** Staging rules, PD/LGD per stage and scenarios as used, for the record (BR-33). */
    @Column(name = "parameters_used", nullable = false, length = 4000)
    private String parametersUsed;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "review_comment", length = 500)
    private String reviewComment;

    public BigDecimal totalEcl() {
        return modelledEcl.add(overlayTotal);
    }
}
