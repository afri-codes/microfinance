package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A field phone bound to an officer (BP-31 step 1, security guide): approved by a supervisor, numbers its own
 * receipts, can be revoked or wiped remotely; the app wipes its local data when told to or when it expires.
 */
@Getter
@Setter
@Entity
@Table(name = "field_devices", uniqueConstraints = {@UniqueConstraint(name = "uq_field_device", columnNames = {"tenant_id", "device_id"}),
        @UniqueConstraint(name = "uq_field_receipt_prefix", columnNames = {"tenant_id", "receipt_prefix"})})
public class FieldDevice extends BaseEntity<UUID> {
    public enum Status { PENDING, ACTIVE, REVOKED, WIPE_PENDING, WIPED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    /** The app's own identifier (installation id). */
    @Column(name = "device_id", nullable = false, length = 100)
    private String deviceId;
    @Column(length = 30)
    private String platform;
    @Column(length = 100)
    private String model;
    /** Public key from the phone's keystore; the app signs challenges with it. */
    @Column(name = "public_key", length = 2000)
    private String publicKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    /** Receipts from this device are numbered PREFIX-000001 onwards (FR-FLD-04). */
    @Column(name = "receipt_prefix", nullable = false, length = 10)
    private String receiptPrefix;
    @Column(name = "last_receipt_no")
    private long lastReceiptNo;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;
    @Column(name = "last_sync_at")
    private LocalDateTime lastSyncAt;
    @Column(name = "last_sync_token", length = 40)
    private String lastSyncToken;
    @Column(name = "wipe_requested_by")
    private UUID wipeRequestedBy;
    @Column(name = "wipe_reason", length = 300)
    private String wipeReason;
    @Version
    private Long version;
}
