package tz.com.microfinace.customer.entities;

/**
 * Lifecycle (BP-11): LEAD, PROSPECT, PENDING_KYC, then ACTIVE and DORMANT back and forth; ACTIVE can become BLOCKED or
 * BLACKLISTED; any status can end in CLOSED.
 */
public enum CustomerStatus {
    LEAD, PROSPECT, PENDING_KYC, ACTIVE, DORMANT, BLOCKED, BLACKLISTED, DECEASED, CLOSED
}
