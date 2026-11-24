package tz.com.microfinace.loans.entities;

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
 * A restructure of a loan (DB loan_restructures, BP-24): the request with its reason and evidence, the simulated new
 * plan the customer agreed to, the approval, and the schedule versions before and after.
 */
@Entity
@Table(name = "loan_restructures", indexes = @Index(name = "ix_loan_restructures_loan", columnList = "tenant_id, loan_id"))
@Getter
@Setter
@NoArgsConstructor
public class LoanRestructure extends BaseEntity<UUID> {
    public enum Status { PENDING_ACCEPTANCE, PENDING_APPROVAL, APPLIED, REJECTED, CANCELLED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private RestructureType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING_ACCEPTANCE;
    /** Illness, business loss, drought ... */
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(name = "evidence_file_id")
    private UUID evidenceFileId;
    @Column(name = "new_tenure", nullable = false)
    private int newTenure;
    @Column(name = "new_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal newRate;
    @Column(name = "moratorium_periods", nullable = false)
    private int moratoriumPeriods;
    /** Overdue interest added to principal instead of falling due on the first new instalment. */
    @Column(name = "capitalise_arrears", nullable = false)
    private boolean capitaliseArrears;
    @Column(name = "waive_penalties", nullable = false)
    private boolean waivePenalties;
    /** The simulation the customer agreed to: old and new schedule, totals (JSON). */
    @Column(nullable = false, columnDefinition = "text")
    private String simulation;
    @Column(name = "old_total_payable", precision = 19, scale = 2)
    private BigDecimal oldTotalPayable;
    @Column(name = "new_total_payable", precision = 19, scale = 2)
    private BigDecimal newTotalPayable;
    // the customer's agreement (BP-24 step 2, addendum by one-time code like an offer, or on paper)
    @Column(name = "otp_hash", length = 64)
    private String otpHash;
    @Column(name = "otp_sent_at")
    private LocalDateTime otpSentAt;
    @Column(name = "otp_attempts", nullable = false)
    private int otpAttempts;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
    /** OTP or WET_SIGNATURE. */
    @Column(name = "accepted_with", length = 20)
    private String acceptedWith;
    @Column(name = "signed_file_id")
    private UUID signedFileId;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
    @Column(name = "applied_on")
    private LocalDate appliedOn;
    @Column(name = "old_version")
    private Integer oldVersion;
    @Column(name = "new_version")
    private Integer newVersion;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    /** SHA-256 of the addendum PDF the customer was given and accepted (BP-24 step 6). */
    @Column(name = "addendum_sha256", length = 64)
    private String addendumSha256;
    /** Part of a bulk moratorium (disaster or seasonal relief), when it is. */
    @Column(name = "batch_id")
    private UUID batchId;
    /** Relief declared by the regulator (e.g. after a disaster): not counted as a restructure, the risk class is not held. */
    @Column(name = "regulatory_relief")
    private boolean regulatoryRelief;
}
