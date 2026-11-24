package tz.com.microfinace.notification.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalTime;
import java.util.UUID;

/**
 * An institution's messaging rules (BP-44): quiet hours in its own time zone, when reminders, notices and offers wait
 * until the morning (receipts and codes still go at once), and whether customers may choose WhatsApp.
 */
@Entity
@Table(name = "notification_settings", uniqueConstraints = @UniqueConstraint(name = "uk_notification_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class NotificationSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** e.g. 20:00; empty = no quiet hours. */
    @Column(name = "quiet_from")
    private LocalTime quietFrom;
    /** e.g. 07:00 */
    @Column(name = "quiet_to")
    private LocalTime quietTo;
    @Column(name = "whatsapp_enabled", nullable = false)
    private Boolean whatsappEnabled = false;
}
