package tz.com.microfinace.keySecrets.services;

/** An entity with personal data in encrypted columns; the backfill moves values left in legacy plaintext columns. */
public interface PersonalDataHolder {
    boolean hasPlaintextPersonalData();

    void encryptPersonalData();
}
