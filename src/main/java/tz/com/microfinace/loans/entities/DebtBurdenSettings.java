package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An institution's over-indebtedness limits (BR-41, BP-64 step 2): above them an application stops, with the reasons,
 * and no one can override it.
 */
@Entity
@Table(name = "debt_burden_settings", uniqueConstraints = @UniqueConstraint(name = "uq_debt_burden_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class DebtBurdenSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** All debt service (ours, other lenders', the new loan) as a percentage of monthly income. */
    @Column(name = "max_debt_service_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal maxDebtServicePercent = BigDecimal.valueOf(50);
    /** Lenders the customer may have at once, this institution included. */
    @Column(name = "max_concurrent_lenders", nullable = false)
    private int maxConcurrentLenders = 3;
    /** A bureau report is needed to go ahead; otherwise declared debts are used when the bureau cannot answer. */
    @Column(name = "bureau_required", nullable = false)
    private boolean bureauRequired;
    /** A report this recent is reused. */
    @Column(name = "bureau_max_age_days", nullable = false)
    private int bureauMaxAgeDays = 30;
    /** Arrears with another lender above this many days stop the application; empty = not checked. */
    @Column(name = "max_other_lender_dpd")
    private Integer maxOtherLenderDpd;
}
