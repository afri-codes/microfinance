package tz.com.microfinace.auth.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Opaque refresh token. Only a SHA-256 hash is stored, so a database leak does not expose usable tokens.
 * Each use rotates it; all tokens from one login share a family so reuse of an old one can revoke the session.
 */
@NotAudited
@Entity
@Table(name = "refresh_tokens", indexes = {
        @Index(name = "idx_refresh_tokens_user", columnList = "user_id"),
        @Index(name = "idx_refresh_tokens_family", columnList = "family_id")})
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
public class RefreshToken {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    /** Set when rotated (replaced by a newer token) or revoked (logout, password change, reuse). */
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
    @Column(name = "revoke_reason", length = 30)
    private String revokeReason;
}
