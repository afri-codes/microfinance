package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A card payment or cash withdrawal (E-44): authorised in real time against the account (a hold on the amount), then
 * cleared (the hold released and the account debited through the card scheme settlement) or reversed.
 */
@Entity
@Table(name = "card_authorisations", uniqueConstraints = @UniqueConstraint(name = "uk_card_auth", columnNames = {"card_id", "auth_id"}),
        indexes = {@Index(name = "ix_card_auth_status", columnList = "tenant_id, status"), @Index(name = "ix_card_auth_card_day", columnList = "card_id, created_at")})
@Getter
@Setter
@NoArgsConstructor
public class CardAuthorisation extends BaseEntity<UUID> {
    public enum Status { APPROVED, DECLINED, CLEARED, REVERSED }

    public enum CardChannel { POS, ECOM, ATM, CONTACTLESS }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "card_id", nullable = false)
    private UUID cardId;
    /** The processor's id of the authorisation (idempotent). */
    @Column(name = "auth_id", nullable = false, length = 100)
    private String authId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    /** What the account is charged, in its currency. */
    @Column(name = "billed_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal billedAmount;
    @Column(length = 120)
    private String merchant;
    @Column(length = 4)
    private String mcc;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CardChannel channel;
    @Column(length = 2)
    private String country;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "decline_reason", length = 200)
    private String declineReason;
    @Column(name = "auth_code", length = 6)
    private String authCode;
    @Column(name = "hold_id")
    private UUID holdId;
    @Column(name = "cleared_amount", precision = 19, scale = 2)
    private BigDecimal clearedAmount;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(name = "settlement_id")
    private UUID settlementId;
    @Column(name = "cleared_at")
    private java.time.LocalDateTime clearedAt;
}
