package tz.com.microfinace.loans.entities;

/** What happens to deferred fees when a borrower pays ahead of the schedule (BP-55). */
public enum EirPrepayment {
    /**
     * Each instalment not yet due releases its EIR share of the fees in proportion to how much of its principal and
     * interest has been received: those cash flows are no longer expected (catch-up, IFRS 9 B5.4.6).
     */
    PROPORTIONAL,
    /** Any payment ahead of the schedule releases all the deferred fees left. */
    RELEASE
}
