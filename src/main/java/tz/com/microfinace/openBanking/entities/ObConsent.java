package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A customer's consent to a third party (BP-60 step 2): which scopes, which accounts, until when; revocable at once. */
@Getter
@Setter
@Entity
@Table(name = "ob_consents", uniqueConstraints = @UniqueConstraint(name = "uq_ob_consent_no", columnNames = "consent_no"))
public class ObConsent extends BaseEntity<UUID> {
    public enum Status { ACTIVE, REVOKED, EXPIRED }

    @Column(name = "consent_no", nullable = false, length = 30)
    private String consentNo;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(nullable = false, length = 500)
    private String scopes;
    /** Savings account and loan ids the customer chose, space-separated. */
    @Column(name = "resource_ids", nullable = false, length = 2000)
    private String resourceIds;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
    @Column(name = "revoked_by", length = 20)
    private String revokedBy;
    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    public boolean live() {
        return status == Status.ACTIVE && expiresAt.isAfter(LocalDateTime.now());
    }
}
