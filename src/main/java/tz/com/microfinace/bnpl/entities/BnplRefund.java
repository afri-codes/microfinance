package tz.com.microfinace.bnpl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A return or refund at the merchant (BP-69 step 5): it reduces what the customer owes on the plan and what the
 * institution owes the merchant; what the customer already paid beyond the reduced price is due back to them.
 */
@Entity
@Table(name = "bnpl_refunds", uniqueConstraints = @UniqueConstraint(name = "uk_bnpl_refund_ref", columnNames = {"checkout_id", "merchant_ref"}))
@Getter
@Setter
@NoArgsConstructor
public class BnplRefund extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Column(name = "checkout_id", nullable = false)
    private UUID checkoutId;
    @Column(name = "merchant_ref", nullable = false, length = 100)
    private String merchantRef;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(length = 500)
    private String reason;
    /** Taken off the plan's balance. */
    @Column(name = "applied_to_plan", nullable = false, precision = 19, scale = 2)
    private BigDecimal appliedToPlan;
    /** More than the plan still owed: held for the customer (unidentified receipts suspense) until paid back. */
    @Column(name = "due_to_customer", nullable = false, precision = 19, scale = 2)
    private BigDecimal dueToCustomer;
    @Column(name = "settlement_id")
    private UUID settlementId;
}
