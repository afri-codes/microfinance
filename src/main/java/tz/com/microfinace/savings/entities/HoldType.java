package tz.com.microfinace.savings.entities;

/** Restrictions on an account (BP-16). */
public enum HoldType {
    /** An amount that cannot be withdrawn (court order, investigation, customer request). */
    HOLD,
    /** An amount pledged as loan collateral. */
    LIEN,
    /** No debits at all. */
    FREEZE
}
