package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Quarterly confirmation that an institution's data, backups and logs are only in its home region (BP-47 controls). */
@Entity
@Table(name = "privacy_residency_attestations", uniqueConstraints = @UniqueConstraint(name = "uk_residency_attestation", columnNames = {"tenant_id", "quarter"}))
@Getter
@Setter
@NoArgsConstructor
public class ResidencyAttestation extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** e.g. 2026-Q4 */
    @Column(nullable = false, length = 7)
    private String quarter;
    @Column(nullable = false, length = 20)
    private String region;
    /** What was checked: database, object storage, backups, log indices, and where each is. */
    @Column(nullable = false, length = 2000)
    private String evidence;
}
