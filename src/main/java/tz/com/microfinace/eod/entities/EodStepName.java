package tz.com.microfinace.eod.entities;

/** End-of-day steps in their order (BP-34). */
public enum EodStepName {
    /** Tills closed, nothing waiting for a second person. */
    PRECHECKS,
    /** Interest falling due, penalties, days past due. */
    LOANS,
    /** Interest accrual and crediting, maturity, fees, dormancy, hold expiry. */
    SAVINGS,
    /** Credit lines: interest accrual, statements and minimum payments, auto-repay, delinquency freeze, expiry (BP-68). */
    CREDIT_LINES,
    /** Every active loan's class and required provision (par_snapshots). */
    PAR_CLASSIFICATION,
    /** Delinquency cases, buckets, promises and collections notices (BP-27). */
    DELINQUENCY,
    /** Foreign-currency monetary balances revalued to the day's rate (BP-53 step 4, IAS 21). */
    FX_REVALUATION,
    /** Subledgers against the ledger; any break holds the day open. */
    RECONCILIATION,
    /** Month end only: loan-loss provision journal for approval (BP-37). */
    PROVISIONING,
    /** Month end only, when IFRS 9 is on: the ECL run for review and approval (BP-54). */
    ECL,
    /** Month end only: straight-line depreciation of the fixed-asset register (BP-34 end of month). */
    DEPRECIATION,
    /** The day's figures per branch for dashboards and the data warehouse (BP-34 step 11). */
    REPORT_SNAPSHOT,
    CLOSE_DAY
}
