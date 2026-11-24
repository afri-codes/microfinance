package tz.com.microfinace.tax.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A monthly return of one tax type (BP-57) from the tax lines, reconciled with the GL tax accounts: prepared by one
 * person, approved by another once the month is closed, filed with the authority's reference, then paid.
 */
@Entity
@Table(name = "tax_returns", uniqueConstraints = @UniqueConstraint(name = "uq_tax_returns", columnNames = {"tenant_id", "period", "tax_type"}))
@Getter
@Setter
@NoArgsConstructor
public class TaxReturn extends BaseEntity<UUID> {
    public enum Status { DRAFT, APPROVED, FILED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 7)
    private String period;
    @Enumerated(EnumType.STRING)
    @Column(name = "tax_type", nullable = false, length = 20)
    private TaxRule.TaxType taxType;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "taxable_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxableAmount;
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount;
    @Column(name = "line_count", nullable = false)
    private int lineCount;
    /** Net credit on the type's tax accounts in the month, per the GL. */
    @Column(name = "gl_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal glAmount;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal difference;
    @Column(name = "difference_explanation", length = 1000)
    private String differenceExplanation;
    /** {"byEvent":{...},"byAccount":{...},"receipts":{"ACCEPTED":3,...}} */
    @Column(columnDefinition = "text")
    private String breakdown;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    /** Whoever built it last. */
    @Column(name = "prepared_by")
    private UUID preparedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "filed_reference", length = 100)
    private String filedReference;
    @Column(name = "filed_at")
    private LocalDateTime filedAt;
    @Column(name = "filed_by")
    private UUID filedBy;
    @Column(name = "payment_entry_id")
    private UUID paymentEntryId;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
}
