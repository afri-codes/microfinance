package tz.com.microfinace.keySecrets.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * A token standing for a sensitive value (BP-52 tokenisation): card number, national ID or account number. The value is
 * kept only here, encrypted with the institution's key; everything outside the vault (partner APIs, reports, logs)
 * carries the token. The blind index gives the same token for the same value.
 */
@Entity
@Table(name = "token_vault", uniqueConstraints = {@UniqueConstraint(name = "uk_vault_token", columnNames = "token"),
        @UniqueConstraint(name = "uk_vault_value", columnNames = {"tenant_id", "kind", "value_index"})})
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class VaultToken extends BaseEntity<UUID> {
    public enum Kind { PAN, NATIONAL_ID, ACCOUNT_NO }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false, length = 40)
    private String token;
    @Column(name = "value_enc", nullable = false, length = 400)
    private String valueEnc;
    @Column(name = "value_index", nullable = false, length = 100)
    private String valueIndex;
    /** Last four characters, safe to show (e.g. a card's last digits). */
    @Column(name = "last_four", length = 4)
    private String lastFour;
}
