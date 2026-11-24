package tz.com.microfinace.loans.entities;

/** A repayment reversal waits for a second person (BP-23). */
public enum LoanTransactionStatus {
    POSTED, REVERSAL_PENDING, REVERSED
}
