package tz.com.microfinace.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Content of a draft version (BP-05 steps 2 to 8). Every edit replaces the whole draft. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class VersionRequest {
    /** ISO 4217; defaults to the institution's base currency. */
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    /** Loan products only. */
    @Valid
    private LoanTerms loanTerms;
    /** Savings products only. */
    @Valid
    private SavingsTerms savingsTerms;
    private Set<RepaymentFrequency> repaymentFrequencies;
    /** Default: PENALTIES, FEES, INTEREST, PRINCIPAL. */
    private List<AllocationComponent> allocationOrder;
    private PrepaymentBehaviour prepaymentBehaviour;
    private List<@Valid ProductFee> fees;
    private List<@Valid ProductPenalty> penalties;
    private Set<CustomerType> eligibleCustomerTypes;
    private Set<CustomerSegment> eligibleSegments;
    @Min(0) @Max(120)
    private Integer minAge;
    @Min(0) @Max(120)
    private Integer maxAge;
    private KycTier minKycTier;
    @Min(1)
    private Integer minLoanCycle;
    @Min(1)
    private Integer maxLoanCycle;
    @DecimalMin("0") @DecimalMax("100")
    private BigDecimal minSavingsRatioPercent;
    @Min(0)
    private Integer minScore;
    /** Branches or service centres selling the product; empty = all. */
    private Set<UUID> availableOrgUnitIds;
    private Set<DocumentType> requiredDocuments;
    /** GL role to account code; all roles the family needs must be mapped before submission. */
    private Map<GlRole, @Pattern(regexp = "[A-Za-z0-9.-]{1,40}", message = "Account codes use letters, digits, . and -") String> glMappings;
    /** Islamic products only: contract type and Sharia board approval (BP-67). */
    private ShariaTerms sharia;
}
