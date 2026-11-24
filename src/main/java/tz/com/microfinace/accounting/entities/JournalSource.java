package tz.com.microfinace.accounting.entities;

/** Where an entry came from. */
public enum JournalSource {
    /** Posted by another package for a business event (disbursement, deposit ...) through the posting engine. */
    SYSTEM,
    /** Prepared by an accountant, approved by a finance manager. */
    MANUAL,
    /** Mirror of an earlier entry. */
    REVERSAL,
    /** Closes income and expenses to retained earnings. */
    YEAR_END
}
