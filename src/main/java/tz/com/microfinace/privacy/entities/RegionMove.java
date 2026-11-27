package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Moving an institution's data to another region (BP-47 step 5): approved by a second person, then writes frozen,
 * copied, verified by checksums, routing switched, and the old copies destroyed with a certificate. Each step is
 * recorded with who did it; the institution is read-only from FROZEN until SWITCHED.
 */
@Entity
@Table(name = "privacy_region_moves", indexes = @Index(name = "ix_region_move_tenant", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class RegionMove extends BaseEntity<UUID> {
    public enum Status { REQUESTED, APPROVED, FROZEN, COPIED, VERIFIED, SWITCHED, OLD_COPIES_DESTROYED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "from_region", nullable = false, length = 20)
    private String fromRegion;
    @Column(name = "to_region", nullable = false, length = 20)
    private String toRegion;
    @Column(nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Status status = Status.REQUESTED;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "source_checksum", length = 128)
    private String sourceChecksum;
    @Column(name = "target_checksum", length = 128)
    private String targetChecksum;
    /** Step log: one line per step with time, actor and note. */
    @Column(name = "steps", columnDefinition = "text")
    private String steps;
    @Column(name = "destruction_certificate", length = 500)
    private String destructionCertificate;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
