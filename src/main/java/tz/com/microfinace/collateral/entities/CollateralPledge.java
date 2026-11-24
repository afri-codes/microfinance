package tz.com.microfinace.collateral.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A lien of an asset for a loan (BP-19 steps 5-6, BP-26 release). Proposed on the application; perfected when a second
 * person confirms the charge is registered (land registry, vehicle registration, chattels) or, for savings, a lien hold
 * is placed; active once the loan is paid out; due for release when the loan closes, and released by two people.
 */
@Entity
@Table(name = "collateral_pledges", indexes = {@Index(name = "ix_collateral_pledges_asset", columnList = "asset_id"),
        @Index(name = "ix_collateral_pledges_application", columnList = "tenant_id, application_id"),
        @Index(name = "ix_collateral_pledges_loan", columnList = "loan_id")})
@Getter
@Setter
@NoArgsConstructor
public class CollateralPledge extends BaseEntity<UUID> {
    public enum Status { PROPOSED, PERFECTED, ACTIVE, RELEASE_DUE, RELEASE_REQUESTED, RELEASED, CANCELLED, ENFORCED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "application_no", nullable = false, length = 40)
    private String applicationNo;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "loan_no", length = 40)
    private String loanNo;
    /** The value the asset secures for this loan: at most its forced-sale value not already pledged elsewhere. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    /** Third-party owner's written consent (the owner is not the borrower). */
    @Column(name = "owner_consent_file_id")
    private UUID ownerConsentFileId;
    /** Where the charge is registered, e.g. "Land Registry Mwanza", "TRA motor vehicle", "BRELA chattels". */
    @Column(name = "lien_registry", length = 120)
    private String lienRegistry;
    @Column(name = "lien_reference", length = 100)
    private String lienReference;
    @Column(name = "lien_file_id")
    private UUID lienFileId;
    /** For savings collateral: the lien hold placed on the account. */
    @Column(name = "savings_hold_id")
    private UUID savingsHoldId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "perfected_by")
    private UUID perfectedBy;
    @Column(name = "perfected_at")
    private LocalDateTime perfectedAt;
    @Column(name = "release_requested_by")
    private UUID releaseRequestedBy;
    @Column(name = "released_by")
    private UUID releasedBy;
    @Column(name = "released_at")
    private LocalDateTime releasedAt;
    /** The discharge or release letter handed to the owner. */
    @Column(name = "release_file_id")
    private UUID releaseFileId;
    @Column(name = "end_reason", length = 300)
    private String endReason;
}
