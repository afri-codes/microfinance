package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** An access or refresh token (BP-60 step 3), kept as a hash and bound to the client's DPoP key (cnf.jkt). */
@Getter
@Setter
@Entity
@Table(name = "ob_tokens", uniqueConstraints = @UniqueConstraint(name = "uq_ob_token_hash", columnNames = "token_hash"))
public class ObToken extends BaseEntity<UUID> {
    public enum Type { ACCESS, REFRESH }

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;
    /** The customer's consent; null for a client-credentials token, which acts for the partner itself (e.g. a BNPL merchant). */
    @Column(name = "consent_id")
    private UUID consentId;
    /** Scopes of a client-credentials token (consent tokens take theirs from the consent). */
    @Column(length = 200)
    private String scopes;
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(nullable = false, length = 64)
    private String jkt;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
}
