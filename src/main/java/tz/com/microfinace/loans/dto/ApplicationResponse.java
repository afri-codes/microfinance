package tz.com.microfinace.loans.dto;

import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationResponse {
    private UUID id;
    private String applicationNo;
    private UUID customerId;
    private UUID productId;
    private UUID productVersionId;
    private String productName;
    private UUID branchId;
    private UUID officerId;
    private String currency;
    private BigDecimal amount;
    private int tenure;
    private RepaymentFrequency frequency;
    private BigDecimal rate;
    private String purpose;
    private ApplicationStatus status;
    private BigDecimal monthlyIncome;
    private BigDecimal monthlyExpenses;
    private BigDecimal otherDebtInstalments;
    private BigDecimal instalmentAmount;
    private BigDecimal totalPayable;
    private BigDecimal apr;
    private List<Guarantor> guarantors;
    private List<Collateral> collateral;
    private List<ApplicationDocument> documents;
    /** Pre-checks the application does not pass yet (BP-17 step 2); it cannot be submitted until this is empty. */
    private List<String> openChecks;
    private UUID recommendedBy;
    private Boolean recommended;
    private String creditMemo;
    private UUID committeeId;
    private List<ApprovalVote> votes;
    private UUID decidedBy;
    private LocalDateTime decidedAt;
    private String decisionComment;
    private LocalDate offerExpiresOn;
    private LocalDateTime acceptedAt;
    private Channel disbursementChannel;
    private UUID disbursementRequestedBy;
    private UUID loanId;
    private UUID createdBy;
    private LocalDateTime createdAt;
    /** A top-up: the loan it pays off at disbursement (BP-25). */
    private UUID refinancesLoanId;
    /** Submitted by a partner under the customer's consent (embedded finance). */
    private String partnerClientId;
    private String partnerReference;
    /** Approval matrix level and when the decision is due (BP-20). */
    private String approvalLevel;
    private java.time.LocalDateTime decisionDueAt;
    /** First tranche when paid in tranches (BP-22). */
    private java.math.BigDecimal firstTrancheAmount;
    /** PENDING, VERIFIED or FAILED when the product asks for a field visit (BP-17). */
    private String fieldVerification;
}
