package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Registered collateral pledged to an application (BP-19), answered by the collateral package. */
public interface CollateralGate {

    /** @param pledges liens proposed or perfected for the application; value their pledged forced-sale value; problems what stops approval */
    record Cover(int pledges, BigDecimal value, List<String> problems) {
    }

    Cover cover(UUID tenantId, UUID applicationId, BigDecimal amount);

    /** Before the payout is requested: every lien of the application is perfected. */
    void requirePerfected(UUID tenantId, UUID applicationId);
}
