package tz.com.microfinace.agency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A customer's cash-in or cash-out at an agent (BP-73 steps 3 and 4), confirmed by a code sent to the customer. */
@Getter
@Setter
@Entity
@Table(name = "agent_transactions", uniqueConstraints = @UniqueConstraint(name = "uq_agent_txn_no", columnNames = {"tenant_id", "transaction_no"}),
        indexes = @Index(name = "ix_agent_txn_agent", columnList = "agent_id, created_at"))
public class AgentTransaction extends BaseEntity<UUID> {
    public enum Type { CASH_IN, CASH_OUT }

    public enum Purpose { SAVINGS_DEPOSIT, LOAN_REPAYMENT, SAVINGS_WITHDRAWAL }

    public enum Status { PENDING_CONFIRMATION, COMPLETED, PENDING_APPROVAL, FAILED, EXPIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;
    @Column(name = "transaction_no", nullable = false, length = 30)
    private String transactionNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Purpose purpose;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "account_id")
    private UUID accountId;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Status status = Status.PENDING_CONFIRMATION;
    @Column(name = "code_hash", length = 64)
    private String codeHash;
    @Column(name = "code_sent_at")
    private LocalDateTime codeSentAt;
    @Column(name = "attempts")
    private int attempts;
    /** The savings or loan transaction it posted. */
    @Column(name = "posted_transaction_id")
    private UUID postedTransactionId;
    @Column(precision = 19, scale = 2)
    private BigDecimal commission;
    @Column(name = "commission_paid_in", length = 7)
    private String commissionPaidIn;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "failure", length = 500)
    private String failure;
}
