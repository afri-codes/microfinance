package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A card fee (E-44): charged to the account, or UNPAID until the account can pay it, or waived by a second person. */
@Entity
@Table(name = "card_fees", uniqueConstraints = @UniqueConstraint(name = "uk_card_fee_reference", columnNames = {"tenant_id", "reference"}),
        indexes = @Index(name = "ix_card_fees_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class CardFee extends BaseEntity<UUID> {
    public enum Type { ISSUANCE, ANNUAL, ATM_WITHDRAWAL, FOREIGN_TRANSACTION }

    public enum Status { CHARGED, UNPAID, WAIVED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "card_id", nullable = false)
    private UUID cardId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Type type;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    /** e.g. ANNUAL:2026-11-23 or ATM:<authId>: one fee per event. */
    @Column(nullable = false, length = 120)
    private String reference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(name = "waiver_requested_by")
    private UUID waiverRequestedBy;
    @Column(name = "waived_by")
    private UUID waivedBy;
    @Column(length = 300)
    private String note;
}
