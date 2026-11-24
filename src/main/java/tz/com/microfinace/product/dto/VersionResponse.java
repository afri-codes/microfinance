package tz.com.microfinace.product.dto;

import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class VersionResponse {
    private UUID id;
    private UUID productId;
    private String productCode;
    private ProductFamily family;
    private ProductCategory category;
    private String productName;
    private int versionNo;
    private VersionStatus status;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    /** ISO 4217 */
    private String currency;
    /** Loan products only. */
    private LoanTerms loanTerms;
    /** Savings products only. */
    private SavingsTerms savingsTerms;
    private Set<RepaymentFrequency> repaymentFrequencies;
    /** Default: PENALTIES, FEES, INTEREST, PRINCIPAL. */
    private List<AllocationComponent> allocationOrder;
    private PrepaymentBehaviour prepaymentBehaviour;
    private List<ProductFee> fees;
    private List<ProductPenalty> penalties;
    private Set<CustomerType> eligibleCustomerTypes;
    private Set<CustomerSegment> eligibleSegments;
    private Integer minAge;
    private Integer maxAge;
    private KycTier minKycTier;
    private Integer minLoanCycle;
    private Integer maxLoanCycle;
    private BigDecimal minSavingsRatioPercent;
    private Integer minScore;
    /** Branches or service centres selling the product; empty = all. */
    private Set<UUID> availableOrgUnitIds;
    private Set<DocumentType> requiredDocuments;
    /** GL role to account code; all roles the family needs must be mapped before submission. */
    private Map<GlRole, String> glMappings;
    /** Islamic products only: contract type and Sharia board approval (BP-67). */
    private ShariaTerms sharia;
    private UUID editedBy;
    private LocalDateTime editedAt;
    private LocalDateTime simulatedAt;
    private UUID submittedBy;
    private LocalDateTime submittedAt;
    private UUID approvedBy;
    private LocalDateTime approvedAt;
    private String reviewComment;
}
