package tz.com.microfinace.insurance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A claim on a policy (BP-45): filed by the officer with documents, decided by the insurer, and its payout applied to
 * the loan, with any surplus paid to the beneficiary's savings account.
 */
@Entity
@Table(name = "insurance_claims", indexes = @Index(name = "ix_claims_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class InsuranceClaim extends BaseEntity<UUID> {
    public enum Status { FILED, APPROVED, REJECTED, PAID }

    public enum ClaimType { DEATH, DISABILITY, ASSET_LOSS, HEALTH }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "claim_no", nullable = false, length = 30)
    private String claimNo;
    @Column(name = "policy_id", nullable = false)
    private UUID policyId;
    @Enumerated(EnumType.STRING)
    @Column(name = "claim_type", nullable = false, length = 20)
    private ClaimType claimType;
    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;
    @Column(nullable = false, length = 1000)
    private String description;
    /** Death certificate, police report, medical report: as uploaded files. */
    @Column(name = "file_ids", nullable = false, length = 1000)
    private String fileIds;
    /** Where any surplus over the loan goes (the beneficiary's or estate's savings account). */
    @Column(name = "beneficiary_account_id")
    private UUID beneficiaryAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.FILED;
    @Column(name = "filed_by", nullable = false)
    private UUID filedBy;
    @Column(name = "insurer_reference", length = 100)
    private String insurerReference;
    @Column(name = "approved_amount", precision = 19, scale = 2)
    private BigDecimal approvedAmount;
    @Column(name = "decision_reason", length = 500)
    private String decisionReason;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "applied_to_loan", precision = 19, scale = 2)
    private BigDecimal appliedToLoan;
    @Column(name = "paid_to_beneficiary", precision = 19, scale = 2)
    private BigDecimal paidToBeneficiary;
    @Column(name = "paid_by")
    private UUID paidBy;
    @Column(name = "payment_reference", length = 100)
    private String paymentReference;
}
