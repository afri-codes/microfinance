package tz.com.microfinace.notification.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A message to a customer (notification.messages). The event key makes each notification go out once. */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "notification_messages",
        uniqueConstraints = @UniqueConstraint(name = "uq_notification_messages_key", columnNames = {"tenant_id", "event_key"}),
        indexes = {@Index(name = "idx_notification_messages_customer", columnList = "tenant_id, customer_id"),
                @Index(name = "idx_notification_messages_created", columnList = "tenant_id, created_at")})
public class NotificationMessage extends BaseEntity<UUID> implements PersonalDataHolder {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationEvent event;
    @Column(name = "event_key", nullable = false, length = 150)
    private String eventKey;
    @Column(nullable = false, length = 10)
    private String channel;
    /** Phone number (digits). */
    @Column(name = "recipient", length = 30)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyRecipient;
    @Column(name = "recipient_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String recipientEnc;
    @Column(nullable = false, length = 5)
    private String language;
    @Column(name = "body", length = 480)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyBody;
    @Column(name = "body_enc", length = 1200)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String bodyEnc;
    /** The institution's template, or empty when the built-in wording was used. */
    @Column(name = "template_id")
    private UUID templateId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageStatus status;
    @Column(length = 300)
    private String reason;
    @Column(name = "queued_at")
    private LocalDateTime queuedAt;
    /** DEFERRED messages go out from then (the end of the institution's quiet hours). */
    @Column(name = "send_after")
    private LocalDateTime sendAfter;
    /** Our id of the SMS at notification-service, which its delivery receipt refers to (BP-44). */
    @Column(name = "delivery_ref", length = 40)
    private String deliveryRef;
    /** When the operator reported the SMS delivered, or failed. */
    @Column(name = "delivery_reported_at")
    private LocalDateTime deliveryReportedAt;

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getRecipient() {
        return recipientEnc != null ? Sealing.open("notification.recipient", recipientEnc) : legacyRecipient;
    }

    public void setRecipient(String value) {
        recipientEnc = Sealing.seal(tenantId, "notification.recipient", value);
        legacyRecipient = recipientEnc == null ? value : null;
    }

    public String getBody() {
        return bodyEnc != null ? Sealing.open("notification.body", bodyEnc) : legacyBody;
    }

    public void setBody(String value) {
        bodyEnc = Sealing.seal(tenantId, "notification.body", value);
        legacyBody = bodyEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyRecipient != null || legacyBody != null;
    }

    @Override
    public void encryptPersonalData() {
        setRecipient(getRecipient());
        setBody(getBody());
    }
}
