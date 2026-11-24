package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.audit.entities.NotAudited;
import tz.com.microfinace.keySecrets.services.FieldCrypto;
import tz.com.microfinace.keySecrets.services.Sealing;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The second step of one sign-in: issued once the password is right, it lives five minutes, takes five wrong codes and
 * is used once. Only hashes of its token and SMS code are kept. Not audited row by row; the sign-in outcome is.
 */
@NotAudited
@Entity
@Table(name = "mfa_challenges", indexes = @Index(name = "ix_mfa_challenges_token", columnList = "token_hash", unique = true))
@Getter
@Setter
@NoArgsConstructor
public class MfaChallenge {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MfaMethod method;
    @Column(name = "sms_code_hash", length = 64)
    private String smsCodeHash;
    @Column(name = "sms_sent_at")
    private LocalDateTime smsSentAt;
    @Column(name = "sms_sends", nullable = false)
    private int smsSends;
    /** The secret offered for enrolment at this sign-in, encrypted with the user's institution (or platform) key. */
    @Column(name = "enroll_secret_enc", length = 300)
    @lombok.Getter(lombok.AccessLevel.NONE) @lombok.Setter(lombok.AccessLevel.NONE)
    private String enrollSecretEnc;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(name = "used_at")
    private LocalDateTime usedAt;
    @Column(name = "ip", length = 64)
    private String ip;

    public String getEnrollSecret() {
        return enrollSecretEnc == null ? null : FieldCrypto.isEncrypted(enrollSecretEnc)
                ? Sealing.open("mfa.enrollSecret", enrollSecretEnc) : enrollSecretEnc;
    }

    /** Without the application (plain unit tests) the secret is kept as is. */
    public void setEnrollSecret(UUID tenantId, String secret) {
        String sealed = Sealing.seal(tenantId, "mfa.enrollSecret", secret);
        enrollSecretEnc = sealed != null ? sealed : secret;
    }
}
