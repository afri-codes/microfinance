package tz.com.microfinace.opsGovernance.entities;

/**
 * Service tiers and their recovery targets (BP-75, NFR-AVL-01/02): tier 1 (ledger, payments, identity) RPO near zero
 * and RTO under 1 hour; tier 2 (origination, collections) RTO 4 hours; tier 3 (reporting, analytics) RTO 24 hours.
 */
public enum ServiceTier {
    TIER_1(5, 60), TIER_2(60, 240), TIER_3(1440, 1440);

    private final int rpoMinutes, rtoMinutes;

    ServiceTier(int rpoMinutes, int rtoMinutes) {
        this.rpoMinutes = rpoMinutes;
        this.rtoMinutes = rtoMinutes;
    }

    public int rpoMinutes() {
        return rpoMinutes;
    }

    public int rtoMinutes() {
        return rtoMinutes;
    }
}
