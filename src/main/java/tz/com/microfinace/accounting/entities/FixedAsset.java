package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An item of property and equipment (BP-34 end of month: "fixed asset depreciation"). Depreciated straight-line from the
 * month after acquisition: (cost - residual value) / useful life, each month end, never below the residual value.
 */
@Entity
@Table(name = "fixed_assets", uniqueConstraints = @UniqueConstraint(name = "uk_fixed_asset_no", columnNames = {"tenant_id", "asset_no"}))
@Getter
@Setter
@NoArgsConstructor
public class FixedAsset extends BaseEntity<UUID> {
    public enum Status { ACTIVE, FULLY_DEPRECIATED, DISPOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "asset_no", nullable = false, length = 30)
    private String assetNo;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal cost;
    @Column(name = "residual_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal residualValue = BigDecimal.ZERO;
    @Column(name = "useful_life_months", nullable = false)
    private int usefulLifeMonths;
    @Column(name = "acquired_on", nullable = false)
    private LocalDate acquiredOn;
    @Column(name = "asset_account", nullable = false, length = 20)
    private String assetAccount = "1410";
    @Column(name = "accumulated_account", nullable = false, length = 20)
    private String accumulatedAccount = "1490";
    @Column(name = "expense_account", nullable = false, length = 20)
    private String expenseAccount = "5440";
    @Column(name = "accumulated_depreciation", nullable = false, precision = 19, scale = 2)
    private BigDecimal accumulatedDepreciation = BigDecimal.ZERO;
    /** The last month end depreciated (yyyy-MM); null before the first. */
    @Column(name = "depreciated_to", length = 7)
    private String depreciatedTo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;
    @Column(name = "disposed_on")
    private LocalDate disposedOn;

    public BigDecimal bookValue() {
        return cost.subtract(accumulatedDepreciation);
    }
}
