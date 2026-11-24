package tz.com.microfinace.opsGovernance.entities;

/** The parts of the platform an incident or a resilience test concerns, each in its tier. */
public enum PlatformComponent {
    LEDGER(ServiceTier.TIER_1), PAYMENTS(ServiceTier.TIER_1), IDENTITY(ServiceTier.TIER_1), SAVINGS(ServiceTier.TIER_1), LOANS(ServiceTier.TIER_1),
    ORIGINATION(ServiceTier.TIER_2), COLLECTIONS(ServiceTier.TIER_2), NOTIFICATIONS(ServiceTier.TIER_2), COMPLIANCE(ServiceTier.TIER_2),
    REPORTING(ServiceTier.TIER_3), ANALYTICS(ServiceTier.TIER_3);

    private final ServiceTier tier;

    PlatformComponent(ServiceTier tier) {
        this.tier = tier;
    }

    public ServiceTier tier() {
        return tier;
    }
}
