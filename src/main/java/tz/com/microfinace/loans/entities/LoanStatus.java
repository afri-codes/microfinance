package tz.com.microfinace.loans.entities;

/** Loan account status. */
public enum LoanStatus {
    ACTIVE, CLOSED,
    /** Removed from the portfolio (BP-30); recovery continues and receipts are recovery income. */
    WRITTEN_OFF
}
