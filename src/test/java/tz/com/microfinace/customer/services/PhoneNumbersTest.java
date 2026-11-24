package tz.com.microfinace.customer.services;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneNumbersTest {
    @Test
    void localAndInternationalFormsOfTheSameNumberMatch() {
        assertThat(PhoneNumbers.normalize("0712 000 001", "TZ")).isEqualTo("+255712000001");
        assertThat(PhoneNumbers.normalize("+255 712-000-001", "TZ")).isEqualTo("+255712000001");
        assertThat(PhoneNumbers.normalize("00255712000001", "TZ")).isEqualTo("+255712000001");
        assertThat(PhoneNumbers.normalize("0722000001", "KE")).isEqualTo("+254722000001");
        assertThat(PhoneNumbers.normalize("  ", "TZ")).isNull();
    }

    @Test
    void rejectsNumbersThatCannotBeNormalised() {
        assertThatThrownBy(() -> PhoneNumbers.normalize("12345", "TZ")).hasMessageContaining("Invalid phone number");
        assertThatThrownBy(() -> PhoneNumbers.normalize("0712000001", "FR")).hasMessageContaining("international format");
    }
}
