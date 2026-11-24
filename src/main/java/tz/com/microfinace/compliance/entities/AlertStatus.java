package tz.com.microfinace.compliance.entities;

/** OPEN waits for triage; CLEARED was a false positive (with reason); ESCALATED went to a case. */
public enum AlertStatus {
    OPEN, CLEARED, ESCALATED
}
