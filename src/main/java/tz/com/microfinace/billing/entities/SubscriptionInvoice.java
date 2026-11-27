package tz.com.microfinace.billing.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The platform's monthly invoice to an institution (BP-02): the plan's price for the month, with that month's metered
 * usage. Paid when platform finance records the payment; voided only by two platform staff.
 */
@Entity
@Table(name = "subscription_invoices", uniqueConstraints = {@UniqueConstraint(name = "uk_subscription_invoice_no", columnNames = "invoice_no"),
        @UniqueConstraint(name = "uk_subscription_invoice_month", columnNames = {"tenant_id", "period"})})
@Getter
@Setter
@NoArgsConstructor
public class SubscriptionInvoice extends BaseEntity<UUID> {
    public enum Status { ISSUED, PAID, VOID_REQUESTED, VOID }

    @Column(name = "invoice_no", nullable = false, length = 30)
    private String invoiceNo;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** yyyy-MM billed */
    @Column(nullable = false, length = 7)
    private String period;
    @Column(name = "plan_code", nullable = false, length = 40)
    private String planCode;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    /** The plan fee; amount = base + overage. */
    @Column(name = "base_amount", precision = 19, scale = 4)
    private BigDecimal baseAmount;
    @Column(name = "overage_amount", precision = 19, scale = 4)
    private BigDecimal overageAmount;
    /** Each overage line: resource, units above the limit, unit price, amount. */
    @Column(name = "overage_detail", length = 2000)
    private String overageDetail;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "usage_id")
    private UUID usageId;
    @Column(name = "issued_on", nullable = false)
    private LocalDate issuedOn;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ISSUED;
    @Column(name = "paid_on")
    private LocalDate paidOn;
    @Column(name = "payment_reference", length = 100)
    private String paymentReference;
    @Column(name = "paid_recorded_by")
    private UUID paidRecordedBy;
    @Column(name = "void_reason", length = 300)
    private String voidReason;
    @Column(name = "void_requested_by")
    private UUID voidRequestedBy;
    @Column(name = "voided_by")
    private UUID voidedBy;
}
