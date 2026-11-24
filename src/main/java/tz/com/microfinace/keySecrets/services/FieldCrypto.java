package tz.com.microfinace.keySecrets.services;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.keySecrets.entities.KeyPurpose;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Field-level encryption of personal data (NFR-SEC-02, MF-DEV-06 4.1): AES-256-GCM under the tenant's data key, the
 * ciphertext bound to tenant and field, and an HMAC-SHA256 blind index with a separate tenant key for fields that are
 * searched by exact value (ID number, phone, email). Entities reach it through {@link #get()} because JPA creates them.
 * <p>
 * Stored form: {@code e1:<key id>:<base64(nonce || ciphertext || tag)>}. A value without the prefix is plaintext written
 * before encryption was turned on; it is read as is and encrypted when the record is next saved (or by the backfill).
 */
@Component
@RequiredArgsConstructor
public class FieldCrypto {
    static final String PREFIX = "e1:";
    private static volatile FieldCrypto instance;

    private final DataKeys dataKeys;

    @PostConstruct
    void install() {
        instance = this;
    }

    /** When the application stops, its keys go with it: nothing in the process keeps encrypting through a closed database. */
    @jakarta.annotation.PreDestroy
    void uninstall() {
        if (instance == this) instance = null;
    }

    /** The application's instance; null outside a running application (plain unit tests), where values stay plaintext. */
    public static FieldCrypto get() {
        return instance;
    }

    /** For tests that want real encryption without the application. */
    public static void install(FieldCrypto crypto) {
        instance = crypto;
    }

    public String encrypt(UUID tenantId, String field, String plaintext) {
        if (plaintext == null) return null;
        DataKeys.Key key = dataKeys.active(tenantId, KeyPurpose.ENCRYPTION);
        byte[] sealed = Aead.encrypt(key.material(), plaintext.getBytes(StandardCharsets.UTF_8), aad(tenantId, field));
        return PREFIX + key.id() + ":" + Base64.getEncoder().encodeToString(sealed);
    }

    public String decrypt(UUID tenantId, String field, String stored) {
        if (stored == null || !isEncrypted(stored)) return stored;
        int sep = stored.indexOf(':', PREFIX.length());
        DataKeys.Key key = dataKeys.byId(UUID.fromString(stored.substring(PREFIX.length(), sep)));
        if (!key.scope().equals(DataKeys.scope(tenantId))) throw new IllegalStateException("The value belongs to another tenant");
        return new String(Aead.decrypt(key.material(), Base64.getDecoder().decode(stored.substring(sep + 1)), aad(tenantId, field)),
                StandardCharsets.UTF_8);
    }

    /**
     * Decrypts with the key the value names, the context being that key's tenant: for records reached only through a
     * tenant-checked parent (a customer's contacts, an application's guarantors).
     */
    public String decrypt(String field, String stored) {
        if (stored == null || !isEncrypted(stored)) return stored;
        int sep = stored.indexOf(':', PREFIX.length());
        DataKeys.Key key = dataKeys.byId(UUID.fromString(stored.substring(PREFIX.length(), sep)));
        return new String(Aead.decrypt(key.material(), Base64.getDecoder().decode(stored.substring(sep + 1)), key.scope() + "|" + field),
                StandardCharsets.UTF_8);
    }

    /** Equal (normalised) values give equal indexes within a tenant, and nothing can be learned from them without the key. */
    public String index(UUID tenantId, String field, String normalized) {
        if (normalized == null) return null;
        return HexFormat.of().formatHex(Aead.hmac(dataKeys.active(tenantId, KeyPurpose.BLIND_INDEX).material(), field + "|" + normalized));
    }

    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    private static String aad(UUID tenantId, String field) {
        return DataKeys.scope(tenantId) + "|" + field;
    }
}
