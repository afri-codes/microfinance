package tz.com.microfinace.savings.entities;

/** Savings transaction types. */
public enum TransactionType {
    DEPOSIT, WITHDRAWAL, FEE, INTEREST, WITHHOLDING_TAX, EARLY_BREAK_PENALTY, REVERSAL,
    /** The balance brought over from the legacy system at cut-over (E-19); never reversed. */
    MIGRATED_BALANCE,
    /** Taken to pay the customer's overdue loan by an approved offset (BP-28 step 6). */
    LOAN_OFFSET,
    /** A dormant balance past the statutory period moved to unclaimed balances payable (BP-16), or restored when the customer came back. */
    UNCLAIMED_TRANSFER,
    /** A credit or debit against a named ledger account: card refunds, chargeback credits and their reversal (E-44). */
    ADJUSTMENT
}
