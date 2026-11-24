package tz.com.microfinace.keySecrets.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A per-tenant data key (BP-52, MF-DEV-06 4.1): random 256 bits, stored only wrapped (AES-256-GCM) under a master key
 * held outside the database. Ciphertexts name the key that made them, so retired keys keep decrypting old values.
 * The wrapped key is named "...Secret" so the audit trail masks it.
 */
@Entity
@Table(name = "data_keys", uniqueConstraints = @UniqueConstraint(name = "uq_data_keys_version", columnNames = {"scope_key", "purpose", "key_version"}))
@Getter
@Setter
@NoArgsConstructor
public class DataKey extends BaseEntity<UUID> {
    /** The tenant id, or PLATFORM for platform staff data. */
    @Column(name = "scope_key", nullable = false, length = 40)
    private String scopeKey;
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KeyPurpose purpose;
    @Column(name = "key_version", nullable = false)
    private int keyVersion;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KeyStatus status;
    /** Which master key wrapped it. */
    @Column(name = "master_key_id", length = 40)
    private String masterKeyId;
    @Column(name = "wrapped_secret", length = 200)
    private String wrappedSecret;
    /** Rotation is due on this date (yearly, BP-52). */
    @Column(name = "rotate_by")
    private LocalDate rotateBy;
    @Column(name = "retired_at")
    private LocalDateTime retiredAt;
    @Column(name = "destroyed_at")
    private LocalDateTime destroyedAt;
}
