package tz.com.microfinace.loans.entities;

/** Loan application lifecycle (BP-17 to BP-22). */
public enum ApplicationStatus {
    /** Being prepared by the loan officer. */
    DRAFT,
    /** Complete and eligible; waiting for the credit analyst. */
    SUBMITTED,
    /** Analyst's recommendation recorded; waiting for the approver or committee. */
    RECOMMENDED,
    /** Approved; the offer waits for the customer's acceptance until it expires. */
    APPROVED,
    ACCEPTED,
    /** Disbursement requested; waiting for a second person to authorise it. */
    DISBURSEMENT_PENDING,
    DISBURSED,
    REJECTED,
    CANCELLED,
    EXPIRED
}
