package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A loan request from draft to disbursement (BP-17 to BP-22). createdBy is the loan officer (maker). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loan_applications",
        uniqueConstraints = @UniqueConstraint(name = "uq_loan_applications_no", columnNames = {"tenant_id", "application_no"}),
        indexes = {@Index(name = "idx_loan_applications_customer", columnList = "tenant_id, customer_id"),
                @Index(name = "idx_loan_applications_status", columnList = "tenant_id, status")})
public class LoanApplication extends BaseEntity<UUID> implements tz.com.microfinace.keySecrets.services.PersonalDataHolder {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "application_no", nullable = false, length = 30)
    private String applicationNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    /** The product version the terms were checked against; locked at approval. */
    @Column(name = "product_version_id", nullable = false)
    private UUID productVersionId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    /** Relationship officer of the loan. */
    /** The loan officer; a partner's draft has none until a member of staff takes it up (embedded finance). */
    @Column(name = "officer_id")
    private UUID officerId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    /** Number of instalments. */
    @Column(nullable = false)
    private int tenure;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RepaymentFrequency frequency;
    /** Nominal annual rate, percent. */
    @Column(nullable = false, precision = 9, scale = 4)
    private BigDecimal rate;
    @Column(length = 500)
    private String purpose;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    // Affordability inputs (BP-17 step 4)
    /** Embedded finance (BP-69): the partner client that submitted it under the customer's consent, and its reference. */
    @Column(name = "partner_client_id", length = 60)
    private String partnerClientId;
    @Column(name = "partner_reference", length = 100)
    private String partnerReference;
    /** A top-up: the active loan this one settles at payout (BP-25). */
    @Column(name = "refinances_loan_id")
    private UUID refinancesLoanId;
    /** A member's application within a group application (BP-32): the group, and the group application. */
    @Column(name = "group_id")
    private UUID groupId;
    @Column(name = "group_application_id")
    private UUID groupApplicationId;
    /** Where it was captured (FR-LON-01): BRANCH (default), FIELD, SELF_SERVICE, USSD, GROUP. */
    @Column(name = "channel", length = 20)
    private String channel;
    @Column(name = "monthly_income", precision = 19, scale = 2)
    private BigDecimal monthlyIncome;
    @Column(name = "monthly_expenses", precision = 19, scale = 2)
    private BigDecimal monthlyExpenses;
    @Column(name = "other_debt_instalments", precision = 19, scale = 2)
    private BigDecimal otherDebtInstalments;

    // From the latest simulation (BP-17 step 3)
    @Column(name = "instalment_amount", precision = 19, scale = 2)
    private BigDecimal instalmentAmount;
    @Column(name = "total_payable", precision = 19, scale = 2)
    private BigDecimal totalPayable;
    @Column(precision = 9, scale = 2)
    private BigDecimal apr;

    @ElementCollection
    @CollectionTable(name = "loan_application_guarantors", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    private List<Guarantor> guarantors = new ArrayList<>();
    @ElementCollection
    @CollectionTable(name = "loan_application_collateral", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    private List<Collateral> collateral = new ArrayList<>();
    @ElementCollection
    @CollectionTable(name = "loan_application_documents", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    private List<ApplicationDocument> documents = new ArrayList<>();
    @ElementCollection
    @CollectionTable(name = "loan_application_votes", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    private List<ApprovalVote> votes = new ArrayList<>();

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "recommended_by")
    private UUID recommendedBy;
    @Column(name = "recommended")
    private Boolean recommended;
    @Column(name = "credit_memo", length = 2000)
    private String creditMemo;
    /** Set when the decision belongs to a committee. */
    @Column(name = "committee_id")
    private UUID committeeId;
    @Column(name = "recommended_at")
    private LocalDateTime recommendedAt;
    /** Paid out in tranches (BP-22): what the first payout lends; the rest of the approved amount follows tranche by tranche. */
    @Column(name = "first_tranche_amount", precision = 19, scale = 2)
    private BigDecimal firstTrancheAmount;
    /** Field verification (BP-17 step 8): PENDING after submission when the product requires it, then VERIFIED or FAILED with the report. */
    @Column(name = "field_verification", length = 20)
    private String fieldVerification;
    /** Who decides under the approval matrix (BP-20): SINGLE or a committee type; BOARD_CREDIT for insiders. */
    @Column(name = "approval_level", length = 30)
    private String approvalLevel;
    /** The decision is due by then; past it, the application is escalated once. */
    @Column(name = "decision_due_at")
    private LocalDateTime decisionDueAt;
    @Column(name = "escalated_at")
    private LocalDateTime escalatedAt;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 1000)
    private String decisionComment;
    @Column(name = "offer_expires_on")
    private LocalDate offerExpiresOn;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
    @Enumerated(EnumType.STRING)
    @Column(name = "disbursement_channel")
    private Channel disbursementChannel;
    @Column(name = "disbursement_reference", length = 100)
    private String disbursementReference;
    @Column(name = "disbursement_requested_by")
    private UUID disbursementRequestedBy;
    @Column(name = "loan_id")
    private UUID loanId;

    public boolean isOpen() {
        return status != ApplicationStatus.DISBURSED && status != ApplicationStatus.REJECTED
                && status != ApplicationStatus.CANCELLED && status != ApplicationStatus.EXPIRED;
    }

    /** Guarantors stored before field encryption still hold a plaintext phone or ID number. */
    @Override
    public boolean hasPlaintextPersonalData() {
        return guarantors.stream().anyMatch(Guarantor::hasPlaintextPersonalData);
    }

    @Override
    public void encryptPersonalData() {
        guarantors.forEach(g -> g.seal(tenantId));
    }
}
