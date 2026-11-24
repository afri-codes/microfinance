package tz.com.microfinace.common;

import java.util.UUID;

/**
 * The subscription plan's limits (BP-02, FR-TEN-02), answered by the billing package so the packages that create
 * clients, loans, branches, users and messages need not know about plans. A limit the plan leaves empty is unlimited.
 */
public interface PlanAllowance {

    enum Resource { CLIENTS, ACTIVE_LOANS, BRANCHES, USERS, SMS_PER_MONTH, STORAGE_MB }

    /** Refuses when adding {@code adding} more would pass the plan's limit. */
    void requireRoom(UUID tenantId, Resource resource, long adding);

    boolean hasRoom(UUID tenantId, Resource resource, long adding);
}
