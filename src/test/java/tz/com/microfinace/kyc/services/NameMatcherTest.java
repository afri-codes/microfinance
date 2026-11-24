package tz.com.microfinace.kyc.services;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NameMatcherTest {
    @Test
    void wordOrderCaseAccentsAndPunctuationDoNotMatter() {
        assertThat(NameMatcher.similarity("Juma, ASHA", "asha juma")).isEqualTo(1.0);
        assertThat(NameMatcher.similarity("José Mbwana", "Jose Mbwana")).isEqualTo(1.0);
    }

    @Test
    void smallSpellingDifferencesScoreHighAndDifferentPeopleLow() {
        assertThat(NameMatcher.similarity("Mohamed Salim", "Mohammed Salim")).isGreaterThan(0.9);
        assertThat(NameMatcher.similarity("Asha Juma", "Baraka Mushi")).isLessThan(0.7);
        assertThat(NameMatcher.similarity("", "Asha")).isZero();
    }
}
