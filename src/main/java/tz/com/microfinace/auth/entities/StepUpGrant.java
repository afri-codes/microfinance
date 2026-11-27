package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Proof that a signed-in user re-entered their password or authenticator code a moment ago (BP-04 controls, BP-52
 * step-up): sensitive actions (approve a disbursement, reverse a payment, export data) require one that has not expired.
 */
@Entity
@Table(name = "step_up_grants", indexes = @Index(name = "ix_step_up_token", columnList = "token_hash", unique = true))
@Getter
@Setter
@NoArgsConstructor
public class StepUpGrant extends BaseEntity<UUID> {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "token_hash", nullable = false, length = 100)
    private String tokenHash;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(length = 20)
    private String method;
}
