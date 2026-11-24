package tz.com.microfinace.cash.services;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Customer cash through tellers' tills, for savings and loans. Institutions that have not set up tills get an empty
 * result and post to their own cash account; once any till is active, cash goes through the teller's open session.
 */
public interface TellerCash {

    /** The till a customer cash movement goes through, and its ledger account. */
    record TillUse(UUID sessionId, UUID tillId, UUID branchId, String accountCode) {
    }

    /**
     * Checks the teller can take in (cashIn) or pay out the amount now: an open session in the currency, the till
     * not over its limit for cash in, and enough cash for a payout. Empty when the institution does not use tills.
     */
    Optional<TillUse> prepare(UUID tenantId, UUID tellerUserId, boolean cashIn, BigDecimal amount, String currency);

    /** Records the movement on the session; call in the same transaction as the posting that used the till's account. */
    void record(UUID tenantId, TillUse use, boolean cashIn, BigDecimal amount, String reference, String narration, UUID actorId);

    /** Takes back the movements recorded with this reference (a reversal); refused once the session has been counted. */
    void reverse(UUID tenantId, String reference, UUID actorId);

    /** True when the amount is above the single-transaction limit of the teller's till in that currency (BR-21). */
    boolean aboveTransactionLimit(UUID tenantId, UUID tellerUserId, BigDecimal amount, String currency);
}
