package tz.com.microfinace.customer.services;

import java.util.Optional;
import java.util.UUID;

/**
 * Lets other packages veto closing a customer (BP-11: only with zero balances, no active loans or guarantees).
 * Savings, loans and collateral each provide a bean; until they exist, nothing blocks closure.
 */
public interface CustomerClosureCheck {

    /** Why the customer cannot be closed now, e.g. "Savings account SA-001 has a balance", or empty. */
    Optional<String> blockingReason(UUID tenantId, UUID customerId);
}
