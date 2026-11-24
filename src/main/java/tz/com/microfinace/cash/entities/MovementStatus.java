package tz.com.microfinace.cash.entities;

/** Vault and till movements need a second person to confirm them (dual custody). */
public enum MovementStatus {
    PENDING,
    /** Transfer sent, not yet received by the other branch. */
    IN_TRANSIT,
    POSTED,
    REJECTED,
    REVERSED
}
