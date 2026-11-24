package tz.com.microfinace.tax.entities;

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
 * An electronic receipt for a posting that charged VAT or excise (BP-57): sent to the authority after the posting
 * commits, retried until accepted; the authority's reference and verification code are kept for the customer's receipt.
 */
@Entity
@Table(name = "tax_fiscal_receipts", uniqueConstraints = {@UniqueConstraint(name = "uq_tax_receipts_entry", columnNames = "journal_entry_id"),
        @UniqueConstraint(name = "uq_tax_receipts_no", columnNames = {"tenant_id", "receipt_no"})},
        indexes = @Index(name = "ix_tax_receipts_status", columnList = "status, next_attempt_at"))
@Getter
@Setter
@NoArgsConstructor
public class FiscalReceipt extends BaseEntity<UUID> {
    public enum Status { PENDING, ACCEPTED, REJECTED, FAILED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "journal_entry_id", nullable = false)
    private UUID journalEntryId;
    @Column(name = "receipt_no", nullable = false, length = 30)
    private String receiptNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaxSettings.Authority authority;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "taxable_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxableAmount;
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;
    @Column(name = "authority_reference", length = 100)
    private String authorityReference;
    @Column(name = "verification_code", length = 100)
    private String verificationCode;
    @Column(name = "verification_url", length = 300)
    private String verificationUrl;
    @Column(name = "last_error", length = 500)
    private String lastError;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
}
