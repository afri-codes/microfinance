package tz.com.microfinace.collateral.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.loans.entities.CollateralType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An asset in the collateral register (BP-19): owned by a customer (the borrower or a third party), valued, pledged to
 * loans through liens and released when they are repaid. Its values are those of the latest approved valuation.
 */
@Entity
@Table(name = "collateral_assets", uniqueConstraints = @UniqueConstraint(name = "uk_collateral_asset_no", columnNames = {"tenant_id", "asset_no"}),
        indexes = {@Index(name = "ix_collateral_assets_owner", columnList = "tenant_id, owner_customer_id"),
                @Index(name = "ix_collateral_assets_reference", columnList = "tenant_id, type, reference")})
@Getter
@Setter
@NoArgsConstructor
public class CollateralAsset extends BaseEntity<UUID> {
    public enum Status { REGISTERED, PLEDGED, REPOSSESSED, DISPOSED, WITHDRAWN }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "asset_no", nullable = false, length = 30)
    private String assetNo;
    @Column(name = "owner_customer_id", nullable = false)
    private UUID ownerCustomerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CollateralType type;
    @Column(nullable = false, length = 300)
    private String description;
    /** Title deed, registration card, serial or tag number: one asset is registered once. */
    @Column(nullable = false, length = 100)
    private String reference;
    @Column(length = 300)
    private String location;
    @Column(nullable = false, length = 3)
    private String currency;
    /** For SAVINGS: the account the lien is held on. */
    @Column(name = "savings_account_id")
    private UUID savingsAccountId;
    @Column(name = "market_value", precision = 19, scale = 2)
    private BigDecimal marketValue;
    @Column(name = "forced_sale_value", precision = 19, scale = 2)
    private BigDecimal forcedSaleValue;
    @Column(name = "valued_on")
    private LocalDate valuedOn;
    @Column(length = 120)
    private String insurer;
    @Column(name = "insurance_policy_no", length = 60)
    private String insurancePolicyNo;
    @Column(name = "insurance_expires_on")
    private LocalDate insuranceExpiresOn;
    /** Ownership documents, photos (comma-separated upload ids). */
    @Column(name = "file_ids", length = 2000)
    private String fileIds;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REGISTERED;
    @Column(name = "legal_case_id")
    private UUID legalCaseId;
}
