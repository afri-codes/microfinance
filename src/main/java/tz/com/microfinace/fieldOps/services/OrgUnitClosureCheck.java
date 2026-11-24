package tz.com.microfinace.fieldOps.services;

import java.util.Optional;
import java.util.UUID;

/**
 * Lets other packages veto closing a unit (BP-03 branch closure: no open customers, users, tills or balances left).
 * Customers and users provide a bean today; tills and accounting add theirs when they exist.
 */
public interface OrgUnitClosureCheck {

    /** Why the unit cannot be closed now, e.g. "12 open customers are still in this branch", or empty. */
    Optional<String> blockingReason(UUID tenantId, UUID orgUnitId);
}
