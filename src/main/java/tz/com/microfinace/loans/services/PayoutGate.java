package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payouts on a bank or instant-payment rail (BP-58), implemented by the payment package. A disbursement on channel
 * RAIL names a payment order as its reference: the order must have passed confirmation of payee (or an approved
 * override) before the payout is requested, and is sent once the disbursement is committed.
 */
public interface PayoutGate {
    /** Refuses unless the order is for this application and ready to send. */
    void requireReady(UUID tenantId, String orderNo, UUID applicationId);

    /** Sends the order for the amount actually paid out, after the disbursement commits. */
    void release(UUID tenantId, String orderNo, UUID loanId, String loanNo, BigDecimal amount, String currency, UUID branchId, UUID actorId);
}
