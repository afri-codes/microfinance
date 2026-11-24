package tz.com.microfinace.eod.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A loan's arrears and class at the end of a business date (par_snapshots). */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "par_snapshots", uniqueConstraints = @UniqueConstraint(name = "uq_par_snapshots_loan_date", columnNames = {"loan_id", "snapshot_date"}),
        indexes = @Index(name = "idx_par_snapshots_tenant_date", columnList = "tenant_id, snapshot_date"))
public class ParSnapshot extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(nullable = false)
    private int dpd;
    @Enumerated(EnumType.STRING)
    @Column(name = "par_class", nullable = false)
    private ParClass parClass;
    @Column(name = "outstanding_principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal outstandingPrincipal;
    @Column(name = "provision_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal provisionRate;
    @Column(name = "provision_required", nullable = false, precision = 19, scale = 2)
    private BigDecimal provisionRequired;
}
