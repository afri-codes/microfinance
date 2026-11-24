package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Paying the processor for cleared card payments: prepared by one person, paid by another (Dr card scheme settlement; Cr bank). */
@Entity
@Table(name = "card_settlements")
@Getter
@Setter
@NoArgsConstructor
public class CardSettlement extends BaseEntity<UUID> {
    public enum Status { PREPARED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "settlement_no", nullable = false, length = 30)
    private String settlementNo;
    @Column(nullable = false)
    private int payments;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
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
