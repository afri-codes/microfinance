package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.product.entities.InterestMethod;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A disbursed loan (BP-22). Balances are the schedule's unpaid amounts; the version column guards concurrent repayments. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loans", uniqueConstraints = @UniqueConstraint(name = "uq_loans_no", columnNames = {"tenant_id", "loan_no"}),
        indexes = {@Index(name = "idx_loans_customer", columnList = "tenant_id, customer_id"), @Index(name = "idx_loans_status", columnList = "tenant_id, status")})
public class Loan extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(name = "product_version_id", nullable = false)
    private UUID productVersionId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal principal;
    @Column(nullable = false, precision = 9, scale = 4)
    private BigDecimal rate;
    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method", nullable = false)
    private InterestMethod interestMethod;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RepaymentFrequency frequency;
    @Column(nullable = false)
    private int tenure;
    @Column(precision = 9, scale = 2)
    private BigDecimal apr;
    @Column(name = "disbursed_on", nullable = false)
    private LocalDate disbursedOn;
    @Column(name = "maturity_date", nullable = false)
    private LocalDate maturityDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LoanStatus status;
    /** Days the oldest unpaid instalment is overdue. */
    @Column(nullable = false)
    private int dpd;
    /** Which loan of the customer this is (1 = first). */
    @Column(name = "loan_cycle", nullable = false)
    private int loanCycle;
    /** Effective interest rate per instalment period (BP-55): discounts the contractual cash flows to the amount lent net of deferred fees. */
    @Column(name = "eir_rate", precision = 19, scale = 12)
    private BigDecimal eirRate;
    /** Fees that are part of the yield, deferred at disbursement and released as interest income at the EIR. */
    @Column(name = "deferred_fees", precision = 19, scale = 2)
    private BigDecimal deferredFees = BigDecimal.ZERO;
    @Column(name = "deferred_released", precision = 19, scale = 2)
    private BigDecimal deferredReleased = BigDecimal.ZERO;
    /** Murabaha (BP-67): profit sold but not yet earned, booked against the receivable (Dr profit receivable; Cr deferred profit). */
    @Column(name = "deferred_profit", precision = 19, scale = 2)
    private BigDecimal deferredProfit = BigDecimal.ZERO;
    /** Restructured (BP-24): flagged for risk until cured. */
    @Column(name = "restructured")
    private Boolean restructured;
    @Column(name = "restructure_count")
    private Integer restructureCount;
    @Column(name = "restructured_on")
    private java.time.LocalDate restructuredOn;
    /** Days past due at restructure: the loan is classed at least this badly until cured (regulator's rule). Empty when cured. */
    @Column(name = "classification_floor_dpd")
    private Integer classificationFloorDpd;
    /** Consecutive instalments paid on time since the restructure. */
    @Column(name = "on_time_since_restructure")
    private Integer onTimeSinceRestructure;
    /** Current schedule version: 1 at payout, one more per restructure. */
    @Column(name = "schedule_version")
    private Integer scheduleVersion;
    /** The borrower may cancel until this date (BP-65). */
    @Column(name = "cooling_off_until")
    private java.time.LocalDate coolingOffUntil;
    /** The group the loan was taken through (BP-32): repaid at its meetings, counted in the group's PAR. */
    @Column(name = "group_id")
    private UUID groupId;
    /** IFRS 9 stage from the last approved ECL run (BP-54); empty before the first. */
    @Column(name = "ifrs9_stage")
    private Integer ifrs9Stage;
    @Column(name = "last_processed_date")
    private LocalDate lastProcessedDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "close_reason")
    private CloseReason closeReason;
    @Column(name = "closed_on")
    private LocalDate closedOn;
    @Version
    private Long version;

    /** Loans from before EIR (E-22) have no value: nothing deferred. */
    public BigDecimal getDeferredFees() {
        return deferredFees == null ? BigDecimal.ZERO : deferredFees;
    }

    public BigDecimal getDeferredProfit() {
        return deferredProfit == null ? BigDecimal.ZERO : deferredProfit;
    }

    public BigDecimal getDeferredReleased() {
        return deferredReleased == null ? BigDecimal.ZERO : deferredReleased;
    }
}
