package tz.com.microfinace.cash.entities;

/** Cash movements of tills and vaults (BP-33). */
public enum MovementType {
    /** Vault to till (float). */
    FLOAT,
    /** Till to vault (excess cash). */
    RETURN,
    /** Customer cash into a till (deposit, repayment). */
    CUSTOMER_IN,
    /** Customer cash out of a till (withdrawal, disbursement). */
    CUSTOMER_OUT,
    /** Vault to bank. */
    BANK_DEPOSIT,
    /** Bank to vault. */
    BANK_WITHDRAWAL,
    /** Vault to another branch's vault, through cash in transit. */
    TRANSFER,
    /** Till cash back to the vault when the session closes. */
    CLOSING_RETURN,
    /** Counted less than expected; charged to the teller. */
    SHORTAGE,
    /** Counted more than expected; held in suspense. */
    OVERAGE,
    /** Vault cash brought over at a data migration cut-over (E-19); its ledger side is the migration journal. */
    OPENING_BALANCE
}
