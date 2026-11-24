package tz.com.microfinace.savings.entities;

/** What happens when a fixed deposit or locked savings term ends (BP-15). */
public enum MaturityInstruction {
    /** Start a new term of the same length with principal and interest. */
    RENEW,
    /** The money becomes available for withdrawal. */
    RELEASE
}
