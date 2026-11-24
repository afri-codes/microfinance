package tz.com.microfinace.notification.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** An institution's SMS wording for an event in one language; built-in wording is used where none is active. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "notification_templates", indexes = @Index(name = "idx_notification_templates_lookup", columnList = "tenant_id, event, language, status"))
public class NotificationTemplate extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationEvent event;
    /** ISO 639-1, e.g. en, sw. */
    @Column(nullable = false, length = 5)
    private String language;
    @Column(nullable = false, length = 480)
    private String body;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TemplateStatus status;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
