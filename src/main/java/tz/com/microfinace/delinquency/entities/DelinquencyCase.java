package tz.com.microfinace.delinquency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One loan's spell in arrears (BP-27 step 4, DB delinquency_cases): bucket, amount at risk, owner and priority. */
@Entity
@Table(name = "delinquency_cases", indexes = {@Index(name = "ix_delinquency_cases_queue", columnList = "tenant_id, status, priority_score"),
        @Index(name = "ix_delinquency_cases_loan", columnList = "tenant_id, loan_id, status")})
@Getter
@Setter
@NoArgsConstructor
public class DelinquencyCase extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Bucket bucket;
    /** The bucket the case opened in (cure rates per bucket). */
    @Enumerated(EnumType.STRING)
    @Column(name = "first_bucket", nullable = false, length = 20)
    private Bucket firstBucket;
    /** The worst bucket the case reached (roll rates). */
    @Enumerated(EnumType.STRING)
    @Column(name = "worst_bucket", nullable = false, length = 20)
    private Bucket worstBucket;
    @Column(nullable = false)
    private int dpd;
    @Column(name = "amount_overdue", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountOverdue;
    @Column(name = "principal_outstanding", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalOutstanding;
    @Column(name = "priority_score", nullable = false)
    private int priorityScore;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CaseStatus status = CaseStatus.OPEN;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;
    @Column(name = "closed_on")
    private LocalDate closedOn;
    @Column(name = "close_reason", length = 200)
    private String closeReason;
    @Column(name = "broken_promises", nullable = false)
    private int brokenPromises;
    @Column(name = "last_action_at")
    private LocalDateTime lastActionAt;
    /** Highest demand letter sent: 0 none, 1, 2, 3 = final. */
    @Column(name = "letters_sent", nullable = false)
    private int lettersSent;
    @Column(name = "last_letter_on")
    private LocalDate lastLetterOn;
}
