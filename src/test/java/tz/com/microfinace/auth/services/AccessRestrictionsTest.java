package tz.com.microfinace.auth.services;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessRestrictionsTest {

    @Test
    void ipsMatchSingleAddressesAndCidrRangesOfTheirOwnFamily() {
        String allowed = "10.20.0.0/16, 196.41.32.7, 2001:db8::/32";
        assertThat(AccessRestrictions.ipAllowed(allowed, "10.20.255.4")).isTrue();
        assertThat(AccessRestrictions.ipAllowed(allowed, "10.21.0.1")).isFalse();
        assertThat(AccessRestrictions.ipAllowed(allowed, "196.41.32.7")).isTrue();
        assertThat(AccessRestrictions.ipAllowed(allowed, "196.41.32.8")).isFalse();
        assertThat(AccessRestrictions.ipAllowed(allowed, "2001:db8:1::5")).isTrue();
        assertThat(AccessRestrictions.ipAllowed(allowed, null)).as("unknown address").isFalse();
    }

    @Test
    void hoursWindowsMayCrossMidnight() {
        assertThat(AccessRestrictions.withinHours("07:00-19:00", LocalTime.of(7, 0))).isTrue();
        assertThat(AccessRestrictions.withinHours("07:00-19:00", LocalTime.of(19, 0))).isFalse();
        assertThat(AccessRestrictions.withinHours("22:00-06:00", LocalTime.of(23, 30))).isTrue();
        assertThat(AccessRestrictions.withinHours("22:00-06:00", LocalTime.of(5, 59))).isTrue();
        assertThat(AccessRestrictions.withinHours("22:00-06:00", LocalTime.of(12, 0))).isFalse();
    }

    @Test
    void badSettingsAreRefused() {
        assertThatThrownBy(() -> AccessRestrictions.validate("10.0.0.0/40", null)).hasMessageContaining("Not an IP");
        assertThatThrownBy(() -> AccessRestrictions.validate(null, "7am-7pm")).hasMessageContaining("HH:mm-HH:mm");
    }
}
