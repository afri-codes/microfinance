package tz.com.microfinace.accounting.entities;

/** PENDING_APPROVAL journals wait for a different user; POSTED ones never change (corrections are reversals). */
public enum JournalStatus {
    PENDING_APPROVAL, POSTED, REJECTED
}
