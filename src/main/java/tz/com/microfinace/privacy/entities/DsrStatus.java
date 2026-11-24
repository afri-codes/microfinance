package tz.com.microfinace.privacy.entities;

/** RECEIVED waits for identity verification; COMPLETED or PARTIAL (with the legal exceptions explained) or REJECTED. */
public enum DsrStatus {
    RECEIVED, VERIFIED, COMPLETED, PARTIAL, REJECTED
}
