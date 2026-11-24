package tz.com.microfinace.documentGeneration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The institution's document signing key (BP-21, E-20): an ECDSA P-256 key held in Vault Transit (never exported) or,
 * where Vault is not used, a local key encrypted with the institution's data key; with the X.509 certificate that
 * signed offers carry.
 */
@Entity
@Table(name = "document_signing_keys", indexes = @Index(name = "ix_signing_keys_tenant", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class SigningKey extends BaseEntity<UUID> {
    public enum Status { ACTIVE, RETIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** "vault:transit/<key>" or "local". */
    @Column(name = "key_ref", nullable = false, length = 150)
    private String keyRef;
    /** Local keys only: the PKCS#8 private key, encrypted. */
    @Column(name = "private_key_enc", length = 2000)
    private String privateKeyEnc;
    @Column(name = "certificate_pem", nullable = false, columnDefinition = "text")
    private String certificatePem;
    @Column(name = "valid_until", nullable = false)
    private LocalDateTime validUntil;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;
}
