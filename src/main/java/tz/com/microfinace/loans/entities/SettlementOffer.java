package tz.com.microfinace.loans.entities;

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
 * A settlement offer to a borrower in arrears (BP-28 step 7): a discount on penalties and interest if the loan is
 * settled by a date. Proposed by recovery, approved by someone else; used by the early settlement it discounts.
 */
@Entity
@Table(name = "settlement_offers", indexes = @Index(name = "ix_settlement_offers_loan", columnList = "tenant_id, loan_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class SettlementOffer extends BaseEntity<UUID> {
    public enum Status { PROPOSED, APPROVED, USED, REJECTED, EXPIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    /** Off the penalties first, then the interest; never the principal. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal discount;
    @Column(name = "valid_until", nullable = false)
    private LocalDate validUntil;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "used_transaction_id")
    private UUID usedTransactionId;
}
