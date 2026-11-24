package tz.com.microfinace.savings.entities;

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

/** A movement on a savings account with its journal (BP-13 to BP-15). createdBy is the teller or system user. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "savings_transactions",
        uniqueConstraints = @UniqueConstraint(name = "uq_savings_transactions_idempotency", columnNames = {"tenant_id", "idempotency_key"}),
        indexes = {@Index(name = "idx_savings_transactions_account", columnList = "account_id, business_date"),
                @Index(name = "idx_savings_transactions_parent", columnList = "parent_id")})
public class SavingsTransaction extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Column(name = "transaction_no", nullable = false, length = 30)
    private String transactionNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Direction direction;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Channel channel;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    /** Channel reference (mobile money receipt, bank reference). */
    @Column(name = "external_ref", length = 100)
    private String externalRef;
    /** Same key twice = the same transaction (BP-13: exactly once). */
    @Column(name = "idempotency_key", length = 150)
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status;
    @Column(name = "balance_after", precision = 19, scale = 2)
    private BigDecimal balanceAfter;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    /** The main transaction a fee or tax line belongs to. */
    @Column(name = "parent_id")
    private UUID parentId;
    @Column(name = "reversal_of_id")
    private UUID reversalOfId;
    @Column(name = "reversed_by_id")
    private UUID reversedById;
    @Column(length = 300)
    private String narration;
    /** Declared for large cash deposits (BP-13 step 2). */
    @Column(name = "source_of_funds", length = 300)
    private String sourceOfFunds;
    /** A deposit received in another currency (BP-53 step 3): what came in, and the customer's rate (1 original = rate account currency). */
    @Column(name = "original_amount", precision = 19, scale = 2)
    private java.math.BigDecimal originalAmount;
    @Column(name = "original_currency", length = 3)
    private String originalCurrency;
    @Column(name = "fx_rate", precision = 19, scale = 8)
    private java.math.BigDecimal fxRate;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "review_comment", length = 500)
    private String reviewComment;

    /** Signed effect on the balance. */
    public BigDecimal signedAmount() {
        return direction == Direction.CREDIT ? amount : amount.negate();
    }
}
