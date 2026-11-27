package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A staff member's passkey (BP-52 "passkey enrolment at joining"): a WebAuthn credential usable as the second factor and for step-up. */
@Entity
@Table(name = "staff_passkeys", uniqueConstraints = @UniqueConstraint(name = "uk_passkey_credential", columnNames = "credential_id"),
        indexes = @Index(name = "ix_passkey_user", columnList = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class StaffPasskey extends BaseEntity<UUID> {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    /** base64url */
    @Column(name = "credential_id", nullable = false, length = 400)
    private String credentialId;
    /** The authenticator's attested credential data (public key, AAGUID), base64. */
    @Column(name = "credential_data", nullable = false, columnDefinition = "text")
    private String credentialData;
    @Column(name = "sign_count", nullable = false)
    private long signCount;
    @Column(length = 100)
    private String name;
    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;
}
