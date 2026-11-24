package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Stops erasure and purge (BP-50): litigation, investigation or regulator request. Placed and released by different
 * people; reviewed quarterly (DB legal_holds).
 */
@Entity
@Table(name = "legal_holds", indexes = @Index(name = "ix_legal_holds_scope", columnList = "tenant_id, scope_type, scope_id"))
@Getter
@Setter
@NoArgsConstructor
public class LegalHold extends BaseEntity<UUID> {
    public enum Scope { CUSTOMER, TENANT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false, length = 20)
    private Scope scopeType;
    /** The customer under hold; null for the whole institution. */
    @Column(name = "scope_id")
    private UUID scopeId;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "review_by", nullable = false)
    private LocalDate reviewBy;
    @Column(name = "released_by")
    private UUID releasedBy;
    @Column(name = "released_at")
    private LocalDateTime releasedAt;
    @Column(name = "release_reason", length = 500)
    private String releaseReason;

    public boolean active() {
        return releasedAt == null;
    }
}
