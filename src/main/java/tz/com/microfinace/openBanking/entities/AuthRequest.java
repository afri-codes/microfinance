package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A pushed authorisation request (BP-60 step 1) and, once the customer approves, its one-time authorisation code. */
@Getter
@Setter
@Entity
@Table(name = "ob_auth_requests", uniqueConstraints = @UniqueConstraint(name = "uq_ob_request_uri", columnNames = "request_uri"))
public class AuthRequest extends BaseEntity<UUID> {
    public enum Status { PENDING, APPROVED, DECLINED, EXPIRED, USED }

    @Column(name = "request_uri", nullable = false, length = 100)
    private String requestUri;
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "redirect_uri", nullable = false, length = 300)
    private String redirectUri;
    @Column(nullable = false, length = 500)
    private String scopes;
    @Column(length = 200)
    private String state;
    @Column(name = "code_challenge", nullable = false, length = 100)
    private String codeChallenge;
    @Column(name = "duration_days", nullable = false)
    private int durationDays;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.PENDING;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "consent_id")
    private UUID consentId;
    @Column(name = "code_hash", length = 64)
    private String codeHash;
    @Column(name = "code_expires_at")
    private LocalDateTime codeExpiresAt;
}
