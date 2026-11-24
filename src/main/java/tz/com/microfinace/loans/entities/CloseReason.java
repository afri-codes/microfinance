package tz.com.microfinace.loans.entities;

/** Why a loan closed (BP-26). */
public enum CloseReason {
    PAID_OFF, EARLY_SETTLED,
    /** Settled from a new (top-up) loan (BP-25). */
    REFINANCED,
    /** Cancelled within the cooling-off period (BP-65). */
    CANCELLED_COOLING_OFF
}
