package tz.com.microfinace.notification.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A customer's choices (BP-44 preferences and consent). Without a row: reminders on, language from the customer record. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "notification_preferences", uniqueConstraints = @UniqueConstraint(name = "uq_notification_preferences_customer", columnNames = {"tenant_id", "customer_id"}))
public class NotificationPreference extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** Repayment reminders and overdue notices; receipts are always sent. */
    @Column(name = "reminders", nullable = false)
    private boolean reminders;
    /** Overrides the customer record's preferred language. */
    @Column(length = 5)
    private String language;
    /** SMS (default), WHATSAPP or PUSH (BP-44); each falls back to SMS when it cannot be delivered. */
    @Column(length = 10)
    private String channel;
}
