package tz.com.microfinace.delinquency.entities;

/** OPEN while in arrears; CURED when the arrears are cleared; CLOSED when the loan ended (paid, settled or written off). */
public enum CaseStatus {
    OPEN, CURED, CLOSED
}
