package tz.com.microfinace.notification.entities;

import java.util.Set;

/**
 * Customer notifications and the {{placeholders}} their templates may use (BP-44). Transactional messages always go
 * out; reminders respect the customer's opt-out.
 */
public enum NotificationEvent {
    SAVINGS_ACCOUNT_OPENED(true, "accountNo"),
    SAVINGS_DEPOSITED(true, "amount", "currency", "accountNo", "balance"),
    SAVINGS_WITHDRAWN(true, "amount", "currency", "accountNo", "balance"),
    ACCOUNT_DORMANT(true, "accountNo"),
    LOAN_APPROVED(true, "amount", "currency", "applicationNo"),
    /** Adverse action notice (BP-18 step 7, BP-63): an automated decline, its main reasons and the right to a human review. */
    LOAN_DECLINED(true, "applicationNo", "reasons"),
    /** The offer letter is ready to sign (BP-21): the key figures go to the customer by SMS. */
    LOAN_OFFER_ISSUED(true, "applicationNo", "amount", "currency", "totalPayable", "instalments", "instalmentAmount", "apr", "expiresOn"),
    LOAN_DISBURSED(true, "amount", "currency", "loanNo", "nextDueDate", "nextDueAmount"),
    REPAYMENT_POSTED(true, "amount", "currency", "loanNo", "outstanding", "nextDueDate", "nextDueAmount"),
    LOAN_CLOSED(true, "loanNo"),
    REPAYMENT_DUE(false, "loanNo", "dueDate", "amountDue", "currency"),
    LOAN_OVERDUE(false, "loanNo", "dueDate", "amountDue", "currency", "daysOverdue"),
    /** Collections notices as the loan moves into the 31, 61 and 91 days past due buckets (BP-27 step 5). */
    COLLECTION_NOTICE_30(false, "loanNo", "amountDue", "currency", "daysOverdue"),
    COLLECTION_NOTICE_60(false, "loanNo", "amountDue", "currency", "daysOverdue"),
    COLLECTION_NOTICE_90(false, "loanNo", "amountDue", "currency", "daysOverdue"),
    /** Marketing: sent only with the customer's MARKETING consent (BP-48, US-21-05). */
    PROMOTION(false, "message"),
    /** A pre-approved top-up offer (BP-25 step 2): marketing, so it needs MARKETING consent. */
    TOP_UP_OFFER(false, "loanNo", "maxAmount", "currency", "expiresOn"),
    /** A short outcome survey after a loan cycle (BP-66): service, answered in the app, USSD or to the officer. */
    CLIENT_SURVEY(false, "cycle"),
    /** A credit line's monthly statement (BP-68): the minimum payment and its due date. */
    CREDIT_LINE_STATEMENT(false, "lineNo", "minimumDue", "currency", "dueOn", "balance"),
    /** The answer to a BAL keyword (BP-44): the customer's savings balances and next loan payment. */
    BALANCE_REPLY(true, "balances"),
    /** The confirmation of a STOP or START keyword (BP-44). */
    PREFERENCE_CONFIRMED(true, "change");

    /** Every template may also use these. */
    public static final Set<String> COMMON = Set.of("name", "institution");

    private final boolean transactional;
    private final Set<String> placeholders;

    NotificationEvent(boolean transactional, String... placeholders) {
        this.transactional = transactional;
        this.placeholders = Set.of(placeholders);
    }

    /** Receipts and account changes: sent even when the customer opted out of reminders. */
    public boolean transactional() {
        return transactional;
    }

    /** Needs MARKETING consent in the consent ledger; reminders and receipts rest on the contract instead. */
    public boolean marketing() {
        return this == PROMOTION || this == TOP_UP_OFFER;
    }

    public Set<String> placeholders() {
        return placeholders;
    }
}
