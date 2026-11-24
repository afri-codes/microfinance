package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A write-off recommendation and, once approved by enough distinct approvers for its size, the write-off itself
 * (BP-30, DB loan_writeoffs). The amounts are kept as the off-balance-sheet memo; later receipts are recoveries.
 */
@Entity
@Table(name = "loan_writeoffs", indexes = @Index(name = "ix_loan_writeoffs_loan", columnList = "tenant_id, loan_id"))
@Getter
@Setter
@NoArgsConstructor
public class LoanWriteOff extends BaseEntity<UUID> {
    public enum Status { PENDING, WRITTEN_OFF, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(nullable = false)
    private int dpd;
    @Column(name = "amount_principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountPrincipal;
    /** Interest receivable on the books (recognised and not paid). */
    @Column(name = "amount_interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountInterest;
    @Column(name = "interest_suspended", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestSuspended = BigDecimal.ZERO;
    /** Penalties owed (cash basis: never on the books), kept for recovery. */
    @Column(name = "amount_penalties", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountPenalties = BigDecimal.ZERO;
    @Column(nullable = false, length = 1000)
    private String reason;
    /** What recovery tried before (BP-30 step 2). */
    @Column(name = "recovery_history", length = 2000)
    private String recoveryHistory;
    @Column(name = "approvals_required", nullable = false)
    private int approvalsRequired;
    @ElementCollection
    @CollectionTable(name = "loan_writeoff_approvals", joinColumns = @JoinColumn(name = "writeoff_id"))
    @Column(name = "approver_id")
    @OrderColumn(name = "position")
    private List<UUID> approvers = new ArrayList<>();
    @Column(name = "decision_comment", length = 1000)
    private String decisionComment;
    @Column(name = "written_off_on")
    private LocalDate writtenOffOn;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    @Column(name = "recovered_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal recoveredAmount = BigDecimal.ZERO;
}
