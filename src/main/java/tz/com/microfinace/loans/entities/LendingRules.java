package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An institution's rules for changing loans after payout (BP-24, BP-25, BP-65): restructure limits and cure, top-up
 * eligibility, the cooling-off period. Set them to the regulator's and the institution's policy.
 */
@Entity
@Table(name = "lending_rules", uniqueConstraints = @UniqueConstraint(name = "uq_lending_rules_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class LendingRules extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Restructures allowed over a loan's life (regulatory limit). */
    @Column(name = "max_restructures", nullable = false)
    private int maxRestructures = 2;
    /** Consecutive on-time instalments after which a restructured loan leaves its kept risk class. */
    @Column(name = "cure_on_time_payments", nullable = false)
    private int cureOnTimePayments = 3;
    /** Top-up: at least this share of the current loan's principal repaid. */
    @Column(name = "top_up_min_repaid_percent", nullable = false, precision = 9, scale = 2)
    private BigDecimal topUpMinRepaidPercent = BigDecimal.valueOf(50);
    /** Top-up: no instalment paid or still unpaid more than this many days late. */
    @Column(name = "top_up_max_late_days", nullable = false)
    private int topUpMaxLateDays = 7;
    /** Days after payout within which the borrower may cancel; 0 = no cooling-off. */
    @Column(name = "cooling_off_days", nullable = false)
    private int coolingOffDays;
}
