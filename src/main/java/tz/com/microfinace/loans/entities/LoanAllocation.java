package tz.com.microfinace.loans.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** What one payment paid of one instalment; kept so a reversal can put the schedule back exactly (BP-23). */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loan_allocations", indexes = @Index(name = "idx_loan_allocations_transaction", columnList = "transaction_id"))
public class LoanAllocation extends BaseEntity<UUID> {

    @Column(name = "transaction_id", nullable = false)
    private UUID transactionId;
    @Column(name = "instalment_id", nullable = false)
    private UUID instalmentId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal principal = BigDecimal.ZERO;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal interest = BigDecimal.ZERO;
    /** Interest paid before it fell due (taken straight to income, not to the receivable). */
    @Column(name = "interest_before_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestBeforeDue = BigDecimal.ZERO;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal fee = BigDecimal.ZERO;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal penalty = BigDecimal.ZERO;
    /** Interest given up on early settlement. */
    /** Suspended interest this payment turned into income. */
    @Column(name = "interest_from_suspense", precision = 19, scale = 2)
    private BigDecimal interestFromSuspense = BigDecimal.ZERO;
    @Column(name = "interest_waived", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestWaived = BigDecimal.ZERO;
    /** Spread fees given up on early settlement. */
    @Column(name = "fee_waived", nullable = false, precision = 19, scale = 2)
    private BigDecimal feeWaived = BigDecimal.ZERO;

    public BigDecimal getInterestFromSuspense() {
        return interestFromSuspense == null ? BigDecimal.ZERO : interestFromSuspense;
    }
}
