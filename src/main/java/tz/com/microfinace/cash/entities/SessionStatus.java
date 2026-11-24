package tz.com.microfinace.cash.entities;

/** A teller's day on a till (BP-33). */
public enum SessionStatus {
    OPEN,
    /** Counted by the teller; waiting for a supervisor to approve the count and take the cash back to the vault. */
    COUNTED,
    CLOSED
}
