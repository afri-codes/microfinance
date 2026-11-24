package tz.com.microfinace.creditLines.entities;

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
 * A revolving credit line (BP-68): a limit drawn in any amounts up to what is available, interest accruing daily on
 * the drawn balance, a minimum payment each month, repayments restoring the limit, a review every few months. Proposed
 * by an officer, approved by someone else.
 */
@Entity
@Table(name = "credit_lines", uniqueConstraints = @UniqueConstraint(name = "uq_credit_lines_no", columnNames = {"tenant_id", "line_no"}),
        indexes = @Index(name = "ix_credit_lines_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class CreditLine extends BaseEntity<UUID> {
    public enum Status { PROPOSED, ACTIVE, FROZEN, EXPIRED, CLOSED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "line_no", nullable = false, length = 30)
    private String lineNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "credit_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal creditLimit;
    /** Annual nominal rate, percent, on the drawn balance, accrued daily (actual/365). */
    @Column(name = "annual_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal annualRate;
    /** Drawdowns allowed until this date; repayments any time. */
    @Column(name = "available_until", nullable = false)
    private LocalDate availableUntil;
    @Column(name = "review_months", nullable = false)
    private int reviewMonths;
    @Column(name = "next_review_on", nullable = false)
    private LocalDate nextReviewOn;
    /** Minimum payment: this percent of the drawn principal, plus the interest, at least the floor. */
    @Column(name = "min_payment_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal minPaymentPercent;
    @Column(name = "min_payment_floor", nullable = false, precision = 19, scale = 2)
    private BigDecimal minPaymentFloor;
    /** Day of the month statements are made (1-28); the minimum is due this many days later. */
    @Column(name = "statement_day", nullable = false)
    private int statementDay;
    @Column(name = "payment_days", nullable = false)
    private int paymentDays;
    /** Savings account the minimum is taken from on its due date, if set. */
    @Column(name = "auto_repay_account_id")
    private UUID autoRepayAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "status_reason", length = 300)
    private String statusReason;
    @Column(name = "drawn_principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal drawnPrincipal = BigDecimal.ZERO;
    /** Accrued interest not yet paid (posted daily to the interest receivable). */
    @Column(name = "interest_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestDue = BigDecimal.ZERO;
    /** Sub-cent interest carried to the next day. */
    @Column(name = "interest_carry", nullable = false, precision = 19, scale = 8)
    private BigDecimal interestCarry = BigDecimal.ZERO;
    @Column(name = "last_accrued_on")
    private LocalDate lastAccruedOn;
    @Column(nullable = false)
    private int dpd;
    @Column(name = "proposal_reason", length = 1000)
    private String proposalReason;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "closed_on")
    private LocalDate closedOn;
    @Version
    private Long version;

    public BigDecimal available() {
        return creditLimit.subtract(drawnPrincipal).max(BigDecimal.ZERO);
    }
}
