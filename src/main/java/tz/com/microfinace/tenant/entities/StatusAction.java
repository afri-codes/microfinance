package tz.com.microfinace.tenant.entities;

/** A status change that needs a second platform admin's approval (FR-TEN-08). */
public enum StatusAction {
    SUSPEND, REACTIVATE,
    /** End of the relationship (BP-02 step 8): data exported, kept for the retention period, then purged. */
    TERMINATE
}
