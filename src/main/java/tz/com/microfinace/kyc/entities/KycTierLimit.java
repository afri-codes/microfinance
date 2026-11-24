package tz.com.microfinace.kyc.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Cumulative limits of a KYC tier in one currency (BP-13 step 2): what a customer verified only to that depth may hold
 * across their savings, pay in a month and take out in a day. An empty limit is unlimited; a customer with no approved
 * tier is held to BASIC.
 */
@Entity
@Table(name = "kyc_tier_limits", uniqueConstraints = @UniqueConstraint(name = "uk_kyc_tier_limit", columnNames = {"tenant_id", "tier", "currency"}))
@Getter
@Setter
@NoArgsConstructor
public class KycTierLimit extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KycTier tier;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "max_balance", precision = 19, scale = 2)
    private BigDecimal maxBalance;
    @Column(name = "max_monthly_credits", precision = 19, scale = 2)
    private BigDecimal maxMonthlyCredits;
    @Column(name = "max_daily_debits", precision = 19, scale = 2)
    private BigDecimal maxDailyDebits;
}
