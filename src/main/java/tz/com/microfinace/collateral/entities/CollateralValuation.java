package tz.com.microfinace.collateral.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A valuation of a registered asset by a valuer, recorded by one person and accepted by another (BP-19 step 4). */
@Entity
@Table(name = "collateral_valuations", indexes = @Index(name = "ix_collateral_valuations_asset", columnList = "asset_id"))
@Getter
@Setter
@NoArgsConstructor
public class CollateralValuation extends BaseEntity<UUID> {
    public enum Status { PENDING, APPROVED, REJECTED }

    @Column(name = "asset_id", nullable = false)
    private UUID assetId;
    @Column(nullable = false, length = 150)
    private String valuer;
    @Column(name = "valued_on", nullable = false)
    private LocalDate valuedOn;
    @Column(name = "market_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal marketValue;
    @Column(name = "forced_sale_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal forcedSaleValue;
    @Column(name = "report_file_id")
    private UUID reportFileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(name = "recorded_by", nullable = false)
    private UUID recordedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(length = 300)
    private String comment;
}
