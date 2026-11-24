package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A debit card on a savings account, issued by the processor. Only the processor's token, the last four digits and the
 * expiry are kept, never the card number. The customer switches channels on and off and sets lower limits.
 */
@Entity
@Table(name = "cards", uniqueConstraints = {@UniqueConstraint(name = "uk_card_token", columnNames = {"tenant_id", "processor_token"}),
        @UniqueConstraint(name = "uk_card_no", columnNames = {"tenant_id", "card_no"})}, indexes = @Index(name = "ix_cards_customer", columnList = "tenant_id, customer_id"))
@Getter
@Setter
@NoArgsConstructor
public class Card extends BaseEntity<UUID> {
    public enum Status { ACTIVE, BLOCKED, LOST, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Our reference for the card (not its number). */
    @Column(name = "card_no", nullable = false, length = 30)
    private String cardNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Column(name = "processor_token", nullable = false, length = 100)
    private String processorToken;
    @Column(nullable = false, length = 4)
    private String last4;
    @Column(name = "expiry_month", nullable = false)
    private int expiryMonth;
    @Column(name = "expiry_year", nullable = false)
    private int expiryYear;
    @Column(name = "name_on_card", nullable = false, length = 30)
    private String nameOnCard;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;
    /** Blocked by the customer (who may unblock it) or by staff (who must). */
    @Column(name = "blocked_by_customer", nullable = false)
    private boolean blockedByCustomer;
    @Column(name = "status_reason", length = 300)
    private String statusReason;
    @Column(name = "pos_enabled", nullable = false)
    private boolean posEnabled = true;
    @Column(name = "ecom_enabled", nullable = false)
    private boolean ecomEnabled;
    @Column(name = "atm_enabled", nullable = false)
    private boolean atmEnabled = true;
    @Column(name = "abroad_enabled", nullable = false)
    private boolean abroadEnabled;
    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit;
    @Column(name = "atm_daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal atmDailyLimit;
    @Column(name = "issued_by")
    private UUID issuedBy;
    /** The last annual fee was charged for the card year starting then. */
    @Column(name = "annual_fee_from")
    private java.time.LocalDate annualFeeFrom;
}
