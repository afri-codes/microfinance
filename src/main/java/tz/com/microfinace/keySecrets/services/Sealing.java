package tz.com.microfinace.keySecrets.services;

import java.util.UUID;

/**
 * Field encryption for entities (BP-52): {@link #seal} encrypts under the tenant's key, {@link #open} decrypts with the
 * key the value names. Without the application (plain unit tests) values pass through unencrypted, which the entities
 * store in their legacy plaintext columns.
 */
public final class Sealing {
    private Sealing() {
    }

    /** The ciphertext, or null when there is nothing to encrypt or encryption is not running. */
    public static String seal(UUID tenantId, String field, String plaintext) {
        FieldCrypto crypto = FieldCrypto.get();
        return crypto == null || plaintext == null ? null : crypto.encrypt(tenantId, field, plaintext);
    }

    public static String open(String field, String stored) {
        if (stored == null) return null;
        FieldCrypto crypto = FieldCrypto.get();
        if (crypto == null) throw new IllegalStateException("Field encryption is not available to read " + field);
        return crypto.decrypt(field, stored);
    }
}
