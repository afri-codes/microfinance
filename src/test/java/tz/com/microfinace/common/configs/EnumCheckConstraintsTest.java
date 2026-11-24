package tz.com.microfinace.common.configs;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EnumCheckConstraintsTest {

    @Test
    void aConstraintMissingAValueIsWidenedAndOneThatFitsIsLeftAlone() {
        String postgres = "CHECK (((type)::text = ANY ((ARRAY['DEPOSIT'::character varying, 'WITHDRAWAL'::character varying])::text[])))";
        var before = new EnumCheckConstraints.EnumColumn("savings_transactions", "type", List.of("DEPOSIT", "WITHDRAWAL"), false);
        var after = new EnumCheckConstraints.EnumColumn("savings_transactions", "type", List.of("DEPOSIT", "WITHDRAWAL", "MIGRATED_BALANCE"), false);
        assertThat(EnumCheckConstraints.fits(postgres, before)).isTrue();
        assertThat(EnumCheckConstraints.fits(postgres, after)).isFalse();

        String ordinal = "CHECK (((status >= 0) AND (status <= 2)))";
        assertThat(EnumCheckConstraints.fits(ordinal, new EnumCheckConstraints.EnumColumn("t", "status", List.of("A", "B", "C"), true))).isTrue();
        assertThat(EnumCheckConstraints.fits(ordinal, new EnumCheckConstraints.EnumColumn("t", "status", List.of("A", "B", "C", "D"), true))).isFalse();
    }
}
