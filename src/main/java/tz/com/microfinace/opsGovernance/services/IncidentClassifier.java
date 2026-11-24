package tz.com.microfinace.opsGovernance.services;

import tz.com.microfinace.opsGovernance.entities.Incident;
import tz.com.microfinace.opsGovernance.entities.ServiceTier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Severity by criteria (BP-74 step 2; example thresholds in line with DORA's major-incident criteria): a criterion met
 * makes the incident MAJOR; severity 1 is a major incident with data lost, large sums at risk or wide reach.
 */
public final class IncidentClassifier {
    static final int MAJOR_TENANTS = 3, MAJOR_CUSTOMERS = 1000, SEV1_TENANTS = 10, SEV1_CUSTOMERS = 10_000;
    static final BigDecimal MAJOR_MONEY = new BigDecimal("10000000"), SEV1_MONEY = new BigDecimal("100000000");

    private IncidentClassifier() {
    }

    public record Classification(int severity, boolean major, List<String> criteria, long durationMinutes) {
    }

    public static Classification classify(Incident i, LocalDateTime now) {
        long minutes = Duration.between(i.getStartedAt(), i.getResolvedAt() != null ? i.getResolvedAt() : now).toMinutes();
        int tenants = i.getAffectedTenants().size();
        ServiceTier tier = i.getComponent().tier();
        List<String> met = new ArrayList<>();
        if (tenants >= MAJOR_TENANTS) met.add(tenants + " institutions affected");
        if (i.getCustomersAffected() >= MAJOR_CUSTOMERS) met.add(i.getCustomersAffected() + " customers affected");
        if (i.isDataLost()) met.add("data lost");
        if (i.getMoneyAtRisk().compareTo(MAJOR_MONEY) >= 0) met.add(i.getMoneyAtRisk().toPlainString() + " at risk");
        if ("HIGH".equals(i.getReputationalImpact())) met.add("high reputational impact");
        if (minutes > tier.rtoMinutes()) met.add("down " + minutes + " minutes, beyond the " + tier + " recovery time of " + tier.rtoMinutes());
        boolean major = !met.isEmpty();
        int severity;
        if (major && (i.isDataLost() || i.getMoneyAtRisk().compareTo(SEV1_MONEY) >= 0 || i.getCustomersAffected() >= SEV1_CUSTOMERS || tenants >= SEV1_TENANTS)) {
            severity = 1;
        } else if (major) {
            severity = 2;
        } else if (tenants > 0 || i.getCustomersAffected() > 0 || tier == ServiceTier.TIER_1) {
            severity = 3;
        } else {
            severity = 4;
        }
        return new Classification(severity, major, met, minutes);
    }
}
