package tz.com.microfinace.socialPerformance.services;

import tz.com.microfinace.socialPerformance.entities.PpiTable;

import java.math.BigDecimal;

/** Test access to the package-private lookup. */
public final class SocialPerformanceAccess {
    private SocialPerformanceAccess() {
    }

    public static BigDecimal likelihood(PpiTable t, int score) {
        return SocialPerformance.likelihood(t, score);
    }
}
