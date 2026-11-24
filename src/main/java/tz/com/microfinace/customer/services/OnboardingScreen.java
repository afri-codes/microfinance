package tz.com.microfinace.customer.services;

import java.util.UUID;

/**
 * A check on a new customer before it is saved (BP-39 identity fraud), answered by the fraud package: refuses an ID
 * number or phone on the internal blacklist, or a phone already used by too many customers.
 */
public interface OnboardingScreen {
    /** The blind indexes of the new customer's ID number and phone (either may be null). */
    void check(UUID tenantId, String idNumberIndex, String phoneIndex, String displayName, UUID actorId);
}
