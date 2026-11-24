package tz.com.microfinace.groups.entities;

/** Kinds of group (BP-10, BP-71). */
public enum GroupType {
    /** Members borrow individually from the institution under a social guarantee. */
    SOLIDARITY,
    /** A larger group or centre that saves and borrows together. */
    VILLAGE_BANK,
    /** Savings group with its own cash box, shares and internal loans; the app keeps the members' ledger. */
    VSLA
}
