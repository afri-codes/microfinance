package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A one-time WebAuthn challenge for one user and purpose (REGISTER, MFA, STEP_UP), valid a few minutes. */
@Entity
@Table(name = "passkey_challenges", indexes = @Index(name = "ix_passkey_challenge", columnList = "user_id, purpose"))
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class PasskeyChallenge extends BaseEntity<UUID> {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(nullable = false, length = 20)
    private String purpose;
    /** base64url */
    @Column(nullable = false, length = 100)
    private String challenge;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}
