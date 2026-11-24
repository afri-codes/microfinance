package tz.com.microfinace.payments.entities;

/** A collection started through payment-service, from our side. */
public enum CollectionStatus {
    /** Sent to payment-service; waiting for the customer (prompt, link or control number). */
    PENDING,
    /** Paid and posted to the loan or savings account. */
    POSTED,
    /** Paid, but the account refused it (e.g. the loan was settled meanwhile): held in suspense for a user to route or refund. */
    NEEDS_ATTENTION,
    /** Routed from suspense by a user. */
    RESOLVED,
    FAILED,
    CANCELLED,
    /** Given back to the payer (from suspense, or by the provider after posting: then the posting needs reversing). */
    REFUNDED
}
