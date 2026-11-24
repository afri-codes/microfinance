package tz.com.microfinace.product.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.kyc.entities.KycTier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The terms of a product, numbered per product (FR-PRD-05). Only a DRAFT is edited; a PUBLISHED version never changes,
 * and accounts keep the version they were opened on. Collections are loaded lazily: read them inside a transaction.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "product_versions",
        uniqueConstraints = @UniqueConstraint(name = "uq_product_versions_no", columnNames = {"product_id", "version_no"}),
        indexes = @Index(name = "idx_product_versions_tenant", columnList = "tenant_id"))
public class ProductVersion extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(name = "version_no", nullable = false)
    private int versionNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VersionStatus status;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "effective_from")
    private LocalDate effectiveFrom;
    /** Set when a later version takes over; the day before that version's effective date. */
    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Embedded
    private LoanTerms loanTerms;
    @Embedded
    private SavingsTerms savingsTerms;

    @ElementCollection
    @CollectionTable(name = "product_version_frequencies", joinColumns = @JoinColumn(name = "product_version_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false)
    private Set<RepaymentFrequency> repaymentFrequencies = new HashSet<>();
    @ElementCollection
    @CollectionTable(name = "product_version_allocation", joinColumns = @JoinColumn(name = "product_version_id"))
    @OrderColumn(name = "position")
    @Enumerated(EnumType.STRING)
    @Column(name = "component", nullable = false)
    private List<AllocationComponent> allocationOrder = new ArrayList<>();
    @Enumerated(EnumType.STRING)
    @Column(name = "prepayment_behaviour")
    private PrepaymentBehaviour prepaymentBehaviour;

    @ElementCollection
    @CollectionTable(name = "product_fees", joinColumns = @JoinColumn(name = "product_version_id"))
    @OrderColumn(name = "position")
    private List<ProductFee> fees = new ArrayList<>();
    @ElementCollection
    @CollectionTable(name = "product_penalties", joinColumns = @JoinColumn(name = "product_version_id"))
    @OrderColumn(name = "position")
    private List<ProductPenalty> penalties = new ArrayList<>();

    // Eligibility (BP-05 step 5); empty sets and null limits mean "no restriction"
    @ElementCollection
    @CollectionTable(name = "product_eligible_customer_types", joinColumns = @JoinColumn(name = "product_version_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "customer_type", nullable = false)
    private Set<CustomerType> eligibleCustomerTypes = new HashSet<>();
    @ElementCollection
    @CollectionTable(name = "product_eligible_segments", joinColumns = @JoinColumn(name = "product_version_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "segment", nullable = false)
    private Set<CustomerSegment> eligibleSegments = new HashSet<>();
    @Column(name = "min_age")
    private Integer minAge;
    @Column(name = "max_age")
    private Integer maxAge;
    @Enumerated(EnumType.STRING)
    @Column(name = "min_kyc_tier")
    private KycTier minKycTier;
    @Column(name = "min_loan_cycle")
    private Integer minLoanCycle;
    @Column(name = "max_loan_cycle")
    private Integer maxLoanCycle;
    /** Compulsory savings as a percentage of the loan amount, e.g. 20. */
    @Column(name = "min_savings_ratio", precision = 9, scale = 4)
    private BigDecimal minSavingsRatioPercent;
    @Column(name = "min_score")
    private Integer minScore;

    /** Branches (operating units) selling the product; empty = every branch. */
    @ElementCollection
    @CollectionTable(name = "product_availability", joinColumns = @JoinColumn(name = "product_version_id"))
    @Column(name = "org_unit_id", nullable = false)
    private Set<UUID> availableOrgUnitIds = new HashSet<>();
    @ElementCollection
    @CollectionTable(name = "product_required_documents", joinColumns = @JoinColumn(name = "product_version_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false)
    private Set<DocumentType> requiredDocuments = new HashSet<>();

    /** Accounting mapping (BP-05 step 8): role to GL account code. */
    @ElementCollection
    @CollectionTable(name = "product_gl_mappings", joinColumns = @JoinColumn(name = "product_version_id"))
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyColumn(name = "gl_role")
    @Column(name = "gl_account_code", nullable = false, length = 40)
    private Map<GlRole, String> glMappings = new EnumMap<>(GlRole.class);

    /** Islamic contract and Sharia approval (BP-67); null for conventional products. */
    @Embedded
    private ShariaTerms sharia;

    /** Maker of the current draft content (last editor). */
    @Column(name = "edited_by")
    private UUID editedBy;
    @Column(name = "edited_at")
    private LocalDateTime editedAt;
    /** Last simulation; it must be newer than the last edit before the draft can be submitted. */
    @Column(name = "simulated_at")
    private LocalDateTime simulatedAt;
    @Column(name = "submitted_by")
    private UUID submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "review_comment", length = 1000)
    private String reviewComment;

    /** Sold on that date: published and inside the effective window. */
    public boolean isEffectiveOn(LocalDate date) {
        return status == VersionStatus.PUBLISHED && effectiveFrom != null && !date.isBefore(effectiveFrom)
                && (effectiveTo == null || !date.isAfter(effectiveTo));
    }
}
