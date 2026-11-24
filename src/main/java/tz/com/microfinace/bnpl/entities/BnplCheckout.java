package tz.com.microfinace.bnpl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A purchase the customer may pay later (BP-69 steps 2 to 4): created by the merchant's system, shown to the customer
 * by its code (typed, or scanned from the QR in store), accepted with the PIN after the key facts, which creates the
 * instalment plan and makes the price owed to the merchant.
 */
@Entity
@Table(name = "bnpl_checkouts", uniqueConstraints = {@UniqueConstraint(name = "uk_bnpl_checkout_code", columnNames = {"tenant_id", "code"}),
        @UniqueConstraint(name = "uk_bnpl_checkout_order", columnNames = {"merchant_id", "order_ref"})},
        indexes = {@Index(name = "ix_bnpl_checkouts_customer", columnList = "tenant_id, customer_id"), @Index(name = "ix_bnpl_checkouts_merchant", columnList = "merchant_id, status")})
@Getter
@Setter
@NoArgsConstructor
public class BnplCheckout extends BaseEntity<UUID> {
    public enum Status { CREATED, APPROVED, DECLINED, CANCELLED, EXPIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Column(nullable = false, length = 12)
    private String code;
    @Column(name = "order_ref", nullable = false, length = 100)
    private String orderRef;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(length = 500)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.CREATED;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(name = "customer_id")
    private UUID customerId;
    private Integer tenure;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private RepaymentFrequency frequency;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "loan_no", length = 40)
    private String loanNo;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decline_reason", length = 500)
    private String declineReason;
    /** The merchant discount on this sale, fixed when it is approved. */
    @Column(name = "discount_amount", precision = 19, scale = 2)
    private BigDecimal discountAmount;
    @Column(precision = 19, scale = 2)
    private BigDecimal refunded = BigDecimal.ZERO;
    @Column(name = "settlement_id")
    private UUID settlementId;

    public BigDecimal getRefunded() {
        return refunded == null ? BigDecimal.ZERO : refunded;
    }
}
