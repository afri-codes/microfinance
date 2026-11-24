package tz.com.microfinace.creditLines.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A movement on a credit line (BP-68): drawdown, repayment (interest first), daily interest. */
@Entity
@Table(name = "credit_line_transactions", uniqueConstraints = @UniqueConstraint(name = "uq_credit_line_tx_ref", columnNames = {"line_id", "reference"}),
        indexes = @Index(name = "ix_credit_line_tx", columnList = "line_id, business_date"))
@Getter
@Setter
@NoArgsConstructor
public class LineTransaction extends BaseEntity<UUID> {
    public enum Type { DRAWDOWN, REPAYMENT, INTEREST }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "line_id", nullable = false)
    private UUID lineId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "principal_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalPart = BigDecimal.ZERO;
    @Column(name = "interest_part", nullable = false, precision = 19, scale = 2)
    private BigDecimal interestPart = BigDecimal.ZERO;
    /** Where the money went or came from (MOBILE_MONEY, BANK, SAVINGS). */
    @Column(length = 20)
    private String channel;
    /** How it was asked for (APP, USSD, BRANCH, AGENT, AUTO). */
    @Column(name = "requested_via", length = 20)
    private String requestedVia;
    /** Idempotency: the same reference on the same line is the same transaction. */
    @Column(nullable = false, length = 100)
    private String reference;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
