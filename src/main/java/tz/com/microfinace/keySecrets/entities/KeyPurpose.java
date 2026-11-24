package tz.com.microfinace.keySecrets.entities;

/** ENCRYPTION protects field values (AES-256-GCM); BLIND_INDEX makes searchable fields matchable (HMAC-SHA256) without decrypting. */
public enum KeyPurpose {
    ENCRYPTION, BLIND_INDEX
}
