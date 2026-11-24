package tz.com.microfinace.loans.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One instalment of a loan's schedule, with what was due and what has been paid of each part. */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loan_instalments", uniqueConstraints = @UniqueConstraint(name = "uq_loan_instalments_no", columnNames = {"loan_id", "number"}))
public class LoanInstalment extends BaseEntity<UUID> {

    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(nullable = false)
    private int number;
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;
    @Column(name = "principal_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalDue = BigDecimal.ZERO;
    @Column(name = "interest_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestDue = BigDecimal.ZERO;
    @Column(name = "fee_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal feeDue = BigDecimal.ZERO;
    @Column(name = "penalty_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal penaltyDue = BigDecimal.ZERO;
    @Column(name = "principal_paid", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalPaid = BigDecimal.ZERO;
    @Column(name = "interest_paid", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestPaid = BigDecimal.ZERO;
    @Column(name = "fee_paid", nullable = false, precision = 19, scale = 2)
    private BigDecimal feePaid = BigDecimal.ZERO;
    @Column(name = "penalty_paid", nullable = false, precision = 19, scale = 2)
    private BigDecimal penaltyPaid = BigDecimal.ZERO;
    /** Interest of this instalment now in interest receivable: recognised when it fell due, not yet paid. */
    @Column(name = "interest_recognised", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestRecognised = BigDecimal.ZERO;
    /** Deferred fees released as interest income on this instalment's due date (EIR minus contractual interest, BP-55). */
    /** The part of interestRecognised held in suspense, not income: the loan was non-performing (BP-27, FR-COL-02). */
    @Column(name = "interest_suspended", precision = 19, scale = 2)
    private BigDecimal interestSuspended = BigDecimal.ZERO;
    @Column(name = "fee_amortisation", precision = 19, scale = 2)
    private BigDecimal feeAmortisation = BigDecimal.ZERO;
    @Column(name = "fee_amortised", precision = 19, scale = 2)
    private BigDecimal feeAmortised = BigDecimal.ZERO;
    /** Last date a penalty was charged on this instalment. */
    @Column(name = "last_penalty_on")
    private LocalDate lastPenaltyOn;
    /** Under dispute (BP-43): no penalties are charged on it until the complaint closes. */
    @Column(name = "penalty_paused")
    private Boolean penaltyPaused;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InstalmentStatus status;
    @Column(name = "paid_on")
    private LocalDate paidOn;

    public BigDecimal principalOutstanding() { return principalDue.subtract(principalPaid); }
    public BigDecimal interestOutstanding() { return interestDue.subtract(interestPaid); }
    public BigDecimal feeOutstanding() { return feeDue.subtract(feePaid); }
    public BigDecimal penaltyOutstanding() { return penaltyDue.subtract(penaltyPaid); }

    public BigDecimal totalOutstanding() {
        return principalOutstanding().add(interestOutstanding()).add(feeOutstanding()).add(penaltyOutstanding());
    }

    public void refreshStatus(LocalDate on) {
        if (status == InstalmentStatus.WAIVED) return;
        boolean anyPaid = principalPaid.signum() > 0 || interestPaid.signum() > 0 || feePaid.signum() > 0 || penaltyPaid.signum() > 0;
        if (totalOutstanding().signum() == 0) {
            status = InstalmentStatus.PAID;
            if (paidOn == null) paidOn = on;
        } else {
            status = anyPaid ? InstalmentStatus.PARTIALLY_PAID : InstalmentStatus.PENDING;
            paidOn = null;
        }
    }

    /** Rows from before non-accrual have no value: nothing suspended. */
    public BigDecimal getInterestSuspended() {
        return interestSuspended == null ? BigDecimal.ZERO : interestSuspended;
    }

    /** Rows from before EIR (E-22, e.g. migrated loans) have no value: nothing to amortise. */
    public BigDecimal getFeeAmortisation() {
        return feeAmortisation == null ? BigDecimal.ZERO : feeAmortisation;
    }

    public BigDecimal getFeeAmortised() {
        return feeAmortised == null ? BigDecimal.ZERO : feeAmortised;
    }
}
