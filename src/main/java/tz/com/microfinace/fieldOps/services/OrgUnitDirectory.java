package tz.com.microfinace.fieldOps.services;

import java.util.UUID;

/**
 * Read-only lookups of the institution's units for other packages (customer, auth). Depends on nothing but the unit
 * table, so any package can use it without creating a dependency cycle.
 */
public interface OrgUnitDirectory {

    /** Refuses unless the id is an active branch or service centre of the tenant (where customers and staff can be placed). */
    void requireOperatingUnit(UUID tenantId, UUID orgUnitId);

    /** Refuses unless the id is an active unit of the tenant. */
    void requireActiveUnit(UUID tenantId, UUID orgUnitId);

    /** The institution's head office, where institution-wide postings (e.g. payment suspense) are booked. */
    java.util.Optional<UUID> headOffice(UUID tenantId);
}
