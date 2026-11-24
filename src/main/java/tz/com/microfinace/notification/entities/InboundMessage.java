package tz.com.microfinace.notification.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An SMS or WhatsApp message a customer sent us (BP-44 two-way): keywords (STOP, START, BAL and their Swahili forms) are
 * answered at once; anything else waits for staff. The sender's number is kept only as its last digits.
 */
@Entity
@Table(name = "inbound_messages", uniqueConstraints = @UniqueConstraint(name = "uk_inbound_provider_id", columnNames = {"tenant_id", "provider_message_id"}),
        indexes = @Index(name = "ix_inbound_messages_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class InboundMessage extends BaseEntity<UUID> {
    public enum Status { HANDLED, UNHANDLED, UNKNOWN_SENDER, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "provider_message_id", nullable = false, length = 100)
    private String providerMessageId;
    @Column(nullable = false, length = 10)
    private String channel;
    @Column(name = "sender_last_digits", length = 4)
    private String senderLastDigits;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(nullable = false, length = 640)
    private String text;
    /** STOP, START, BAL or empty for free text. */
    @Column(length = 10)
    private String keyword;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "handled_by")
    private UUID handledBy;
    @Column(name = "handled_at")
    private LocalDateTime handledAt;
    @Column(length = 500)
    private String note;
}
