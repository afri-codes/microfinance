package tz.com.microfinace.savings.entities;

/** Account lifecycle (BP-12, BP-16). */
public enum SavingsAccountStatus {
    /** Opened; waiting for the minimum opening deposit. */
    PENDING_FUNDING,
    ACTIVE,
    /** No customer transaction for the product's dormancy period: credits allowed, debits blocked until reactivated. */
    DORMANT,
    CLOSED
}
