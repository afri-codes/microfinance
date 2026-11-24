package tz.com.microfinace.loans.entities;

/** Movements on a loan account. */
public enum LoanTransactionType {
    DISBURSEMENT, REPAYMENT, EARLY_SETTLEMENT, PENALTY, REVERSAL,
    /** The outstanding balance brought over from the legacy system at cut-over (E-19); never reversed. */
    MIGRATED_BALANCE,
    /** Removal from the portfolio (BP-30). */
    WRITE_OFF,
    /** Money received on a written-off loan: recovery income (BP-30 step 6). */
    RECOVERY,
    /** The loan cancelled within the cooling-off period (BP-65). */
    COOLING_OFF_CANCELLATION,
    /** Overdue interest added to principal by a restructure (BP-24). */
    CAPITALISATION
}
