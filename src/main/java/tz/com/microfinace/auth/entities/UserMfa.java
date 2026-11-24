package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.keySecrets.services.FieldCrypto;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A user's second factor: the authenticator app's secret, the last code step used (no replay) and the hashes of the
 * one-time recovery codes. The secrets are encrypted with the institution's (or the platform's) data key (BP-52) and
 * masked in the audit trail by their names.
 */
@Entity
@Table(name = "user_mfa", uniqueConstraints = @UniqueConstraint(name = "uq_user_mfa_user", columnNames = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class UserMfa extends BaseEntity<UUID> {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "tenant_id")
    private UUID tenantId;
    /** Before field encryption: plaintext, cleared once encrypted. */
    @Column(name = "totp_secret", length = 64)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyTotpSecret;
    @Column(name = "totp_secret_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String totpSecretEnc;
    @Column(name = "totp_enabled", nullable = false)
    private boolean totpEnabled;
    @Column(name = "enabled_at")
    private LocalDateTime enabledAt;
    /** A secret being set up from the profile, until its first code confirms it. */
    @Column(name = "pending_secret", length = 64)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyPendingSecret;
    @Column(name = "pending_secret_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String pendingSecretEnc;
    @Column(name = "last_used_step", nullable = false)
    private long lastUsedStep = -1;
    /** SHA-256 hashes of the unused recovery codes, comma separated. */
    @Column(name = "recovery_code_hashes", length = 1000)
    private String recoveryCodeHashes;

    public UserMfa(UUID userId, UUID tenantId) {
        this.userId = userId;
        this.tenantId = tenantId;
    }

    public String getTotpSecret() {
        return read("totpSecret", totpSecretEnc, legacyTotpSecret);
    }

    public void setTotpSecret(String value) {
        totpSecretEnc = write("totpSecret", value);
        legacyTotpSecret = totpSecretEnc == null ? value : null;
    }

    public String getPendingSecret() {
        return read("pendingSecret", pendingSecretEnc, legacyPendingSecret);
    }

    public void setPendingSecret(String value) {
        pendingSecretEnc = write("pendingSecret", value);
        legacyPendingSecret = pendingSecretEnc == null ? value : null;
    }

    /** Re-encrypts both secrets with the current key (backfill, rotation). */
    public void encryptSecrets() {
        setTotpSecret(getTotpSecret());
        setPendingSecret(getPendingSecret());
    }

    public boolean hasPlaintextSecrets() {
        return legacyTotpSecret != null || legacyPendingSecret != null;
    }

    private String read(String field, String encrypted, String legacy) {
        if (encrypted == null) return legacy;
        FieldCrypto crypto = FieldCrypto.get();
        if (crypto == null) throw new IllegalStateException("Field encryption is not available to read " + field);
        return crypto.decrypt(tenantId, "userMfa." + field, encrypted);
    }

    private String write(String field, String value) {
        FieldCrypto crypto = FieldCrypto.get();
        return crypto == null || value == null ? null : crypto.encrypt(tenantId, "userMfa." + field, value);
    }
}
