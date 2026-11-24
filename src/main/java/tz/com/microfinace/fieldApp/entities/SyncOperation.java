package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One offline operation uploaded by the field app (FR-FLD-02): applied once per client id, its result kept, and a
 * conflict queued for the supervisor with the server's state at the time.
 */
@Getter
@Setter
@Entity
@Table(name = "sync_operations", uniqueConstraints = @UniqueConstraint(name = "uq_sync_client_id", columnNames = {"tenant_id", "client_id"}),
        indexes = @Index(name = "ix_sync_ops_status", columnList = "tenant_id, status"))
public class SyncOperation extends BaseEntity<UUID> {
    public enum Status { APPLIED, CONFLICT, REJECTED, RESOLVED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "device_id", nullable = false, length = 100)
    private String deviceId;
    @Column(name = "batch_id", length = 100)
    private String batchId;
    @Column(name = "client_id", nullable = false, length = 100)
    private String clientId;
    @Column(nullable = false, length = 40)
    private String type;
    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Column(columnDefinition = "text")
    private String payload;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(length = 60)
    private String reason;
    @Column(length = 1000)
    private String detail;
    @Column(name = "server_id", length = 60)
    private String serverId;
    @Column(name = "server_state", columnDefinition = "text")
    private String serverState;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
    @Column(length = 500)
    private String resolution;
}
