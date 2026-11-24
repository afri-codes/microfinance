package tz.com.microfinace.tax.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Tax charged or withheld by one posting (BP-57): what it was charged on, the rate and the tax, signed (a reversal is
 * negative), from the journal line on the tax account. Monthly returns are built from these and reconciled with the GL.
 */
@Entity
@Table(name = "tax_lines", indexes = {@Index(name = "ix_tax_lines_period", columnList = "tenant_id, period, tax_type"),
        @Index(name = "ix_tax_lines_entry", columnList = "journal_entry_id")})
@Getter
@Setter
@NoArgsConstructor
public class TaxLine extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "journal_entry_id", nullable = false)
    private UUID journalEntryId;
    @Column(name = "entry_no", nullable = false, length = 30)
    private String entryNo;
    @Column(name = "line_no", nullable = false)
    private int lineNo;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    /** yyyy-MM of the business date. */
    @Column(nullable = false, length = 7)
    private String period;
    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;
    @Column(name = "account_code", nullable = false, length = 20)
    private String accountCode;
    @Enumerated(EnumType.STRING)
    @Column(name = "tax_type", nullable = false, length = 20)
    private TaxRule.TaxType taxType;
    @Column(nullable = false, length = 3)
    private String currency;
    /** Null when the posting did not say (a manual journal on the tax account). */
    @Column(name = "taxable_amount", precision = 19, scale = 4)
    private BigDecimal taxableAmount;
    @Column(precision = 9, scale = 4)
    private BigDecimal rate;
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount;
    /** In the institution's base currency, as the GL holds it. */
    @Column(name = "base_tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal baseTaxAmount;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "product_id")
    private UUID productId;
    @Column(name = "receipt_id")
    private UUID receiptId;
}
