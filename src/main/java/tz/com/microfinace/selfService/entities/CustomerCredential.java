package tz.com.microfinace.selfService.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer's self-service credential (FR-IAM-09, security guide): the sign-in account and a 4 to 6 digit PIN, kept
 * only as a hash on the server, shared by the app, portal and USSD; locked after five wrong tries.
 */
@Getter
@Setter
@Entity
@Table(name = "customer_credentials", uniqueConstraints = {@UniqueConstraint(name = "uq_customer_credential", columnNames = {"tenant_id", "customer_id"}),
        @UniqueConstraint(name = "uq_customer_credential_user", columnNames = "user_id")})
public class CustomerCredential extends BaseEntity<UUID> {
    public enum Status { ACTIVE, LOCKED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "pin_hash", length = 100)
    private String pinHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;
    @Column(name = "pin_failures", nullable = false)
    private int pinFailures;
    @Column(name = "locked_at")
    private LocalDateTime lockedAt;
    @Column(name = "pin_set_at")
    private LocalDateTime pinSetAt;
    @Column(name = "last_sign_in_at")
    private LocalDateTime lastSignInAt;
    @Column(name = "last_channel", length = 10)
    private String lastChannel;
    @Version
    private Long version;
}
