package tz.com.microfinace.collateral.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** The institution's collateral policy (BP-19): cover needed, how old a valuation may be, when to revalue. */
@Entity
@Table(name = "collateral_settings", uniqueConstraints = @UniqueConstraint(name = "uk_collateral_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class CollateralSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Pledged forced-sale value as a percentage of the loan amount, needed before approval when liens are used. */
    @Column(name = "min_cover_percent", nullable = false, precision = 7, scale = 2)
    private BigDecimal minCoverPercent = new BigDecimal("100");
    /** A valuation older than this cannot back a new pledge. */
    @Column(name = "max_valuation_age_months", nullable = false)
    private Integer maxValuationAgeMonths = 12;
    /** Pledged assets are revalued this often while the loan runs. */
    @Column(name = "revaluation_months", nullable = false)
    private Integer revaluationMonths = 24;
    /** Days before an insurance expiry that the asset shows as due. */
    @Column(name = "insurance_notice_days", nullable = false)
    private Integer insuranceNoticeDays = 30;
}
