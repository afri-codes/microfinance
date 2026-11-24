package tz.com.microfinace.bnpl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Paying a merchant (BP-69 step 4): the sales financed since the last settlement less the refunds and the merchant
 * discount. Prepared by one person, paid by another: Dr merchant payable; Cr bank (net) and merchant discount income.
 */
@Entity
@Table(name = "bnpl_settlements", indexes = @Index(name = "ix_bnpl_settlements_merchant", columnList = "merchant_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class BnplSettlement extends BaseEntity<UUID> {
    public enum Status { PREPARED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Column(name = "settlement_no", nullable = false, length = 30)
    private String settlementNo;
    @Column(nullable = false)
    private int sales;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal gross;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal refunds;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal discount;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal net;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "paid_by")
    private UUID paidBy;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
    @Column(name = "bank_reference", length = 100)
    private String bankReference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
