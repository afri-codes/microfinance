package tz.com.microfinace.savings.entities;

/**
 * POSTED moved money; PENDING_APPROVAL withdrawals reserve the amount until a different user decides; HELD ones are
 * held by AML monitoring until compliance releases or blocks them (BP-61).
 */
public enum TransactionStatus {
    POSTED, PENDING_APPROVAL, REJECTED, REVERSED, HELD,
    /** A mobile-money withdrawal sent by the system: the amount stays reserved until the provider confirms (BP-14 controls). */
    PENDING_PAYOUT
}
