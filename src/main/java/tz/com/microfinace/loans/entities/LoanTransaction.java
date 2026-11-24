package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A money movement on a loan with its split by component and its journal (BP-22, BP-23). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loan_transactions",
        uniqueConstraints = @UniqueConstraint(name = "uq_loan_transactions_idempotency", columnNames = {"tenant_id", "idempotency_key"}),
        indexes = @Index(name = "idx_loan_transactions_loan", columnList = "loan_id, business_date"))
public class LoanTransaction extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "transaction_no", nullable = false, length = 30)
    private String transactionNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LoanTransactionType type;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "principal_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalPart = BigDecimal.ZERO;
    @Column(name = "interest_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestPart = BigDecimal.ZERO;
    @Column(name = "fee_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal feePart = BigDecimal.ZERO;
    @Column(name = "penalty_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal penaltyPart = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column
    private Channel channel;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(name = "external_ref", length = 100)
    private String externalRef;
    @Column(name = "idempotency_key", length = 150)
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LoanTransactionStatus status;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    @Column(name = "reversal_of_id")
    private UUID reversalOfId;
    @Column(length = 300)
    private String narration;
    @Column(name = "reversal_requested_by")
    private UUID reversalRequestedBy;
    @Column(name = "reversal_reason", length = 500)
    private String reversalReason;
    @Column(name = "reversed_by")
    private UUID reversedBy;
    @Column(name = "reversed_at")
    private LocalDateTime reversedAt;
}
