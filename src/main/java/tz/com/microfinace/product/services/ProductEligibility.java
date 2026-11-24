package tz.com.microfinace.product.services;

import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.product.dto.VersionResponse;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A product version's customer eligibility rules (BP-05 step 5), shared by savings and loans. */
public final class ProductEligibility {

    private ProductEligibility() {
    }

    /** The rules the customer does not meet, e.g. "for the [WOMEN] segments"; empty when eligible. */
    public static List<String> unmet(CustomerProductView c, VersionResponse v, Optional<KycTier> approvedTier, LocalDate today) {
        List<String> reasons = new ArrayList<>();
        if (v.getEligibleCustomerTypes() != null && !v.getEligibleCustomerTypes().isEmpty() && !v.getEligibleCustomerTypes().contains(c.type())) {
            reasons.add("for " + v.getEligibleCustomerTypes() + " customers");
        }
        if (v.getEligibleSegments() != null && !v.getEligibleSegments().isEmpty() && (c.segment() == null || !v.getEligibleSegments().contains(c.segment()))) {
            reasons.add("for the " + v.getEligibleSegments() + " segments");
        }
        if (c.dateOfBirth() != null && (v.getMinAge() != null || v.getMaxAge() != null)) {
            int age = Period.between(c.dateOfBirth(), today).getYears();
            if ((v.getMinAge() != null && age < v.getMinAge()) || (v.getMaxAge() != null && age > v.getMaxAge())) {
                reasons.add("for ages " + Optional.ofNullable(v.getMinAge()).orElse(0) + " to " + Optional.ofNullable(v.getMaxAge()).map(String::valueOf).orElse("any"));
            }
        }
        if (v.getMinKycTier() != null) {
            KycTier tier = approvedTier.orElse(null);
            if (tier == null || tier.ordinal() < v.getMinKycTier().ordinal()) {
                reasons.add("with " + v.getMinKycTier() + " KYC (customer has " + (tier == null ? "none current" : tier) + ")");
            }
        }
        return reasons;
    }
}
