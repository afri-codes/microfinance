package tz.com.microfinace.payments.services;

import tz.com.microfinace.payments.entities.MobilePayout;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A mobile-money payout reached its end: paid (by the provider, or another way recorded by a person) or failed.
 * Lending settles the disbursement's in-transit account; savings posts or releases the withdrawal.
 *
 * @param paidFromAccount when paid another way, the ledger account the money left from; null when the provider paid it
 */
public record MobilePayoutSettled(UUID payoutId, MobilePayout.Kind kind, UUID tenantId, UUID targetId, boolean paid, BigDecimal amount, String currency,
                                  String reference, String paidFromAccount, UUID branchId, UUID actorId) {
}
