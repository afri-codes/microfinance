package tz.com.microfinace.keySecrets.entities;

/** ACTIVE encrypts new values; RETIRED only decrypts older ones; DESTROYED is gone for good (crypto-shredding at tenant exit). */
public enum KeyStatus {
    ACTIVE, RETIRED, DESTROYED
}
