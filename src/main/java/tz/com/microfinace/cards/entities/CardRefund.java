package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A merchant refund (credit) on a card, sent by the processor (E-44): the customer is credited; it nets the next settlement. */
@Entity
@Table(name = "card_refunds", uniqueConstraints = @UniqueConstraint(name = "uk_card_refund", columnNames = {"card_id", "refund_id"}),
        indexes = @Index(name = "ix_card_refunds_settlement", columnList = "tenant_id, settlement_id"))
@Getter
@Setter
@NoArgsConstructor
public class CardRefund extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "card_id", nullable = false)
    private UUID cardId;
    /** The processor's id of the refund. */
    @Column(name = "refund_id", nullable = false, length = 64)
    private String refundId;
    /** The payment refunded, when the processor knows it. */
    @Column(name = "original_auth_id", length = 64)
    private String originalAuthId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(length = 120)
    private String merchant;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(name = "settlement_id")
    private UUID settlementId;
}
