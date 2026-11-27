package tz.com.microfinace.customer.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.entities.CustomerType;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileCompletenessTest {

    @Test
    void anEmptyIndividualProfileNamesEverythingMissing() {
        Customer c = new Customer();
        c.setType(CustomerType.INDIVIDUAL);
        ProfileCompleteness.Score s = ProfileCompleteness.of(c);
        assertThat(s.percent()).isZero();
        assertThat(s.missing()).contains("date of birth", "next of kin", "GPS position of an address");
    }

    @Test
    void scoreIsTheShareOfItemsPresent() {
        Customer c = new Customer();
        c.setType(CustomerType.INDIVIDUAL);
        c.setGender(tz.com.microfinace.customer.entities.Gender.values()[0]);
        c.setDependants(2);
        c.setOfficerId(java.util.UUID.randomUUID());
        ProfileCompleteness.Score s = ProfileCompleteness.of(c);
        assertThat(s.percent()).isEqualTo(Math.round(100f * 3 / 14));
        assertThat(s.missing()).doesNotContain("gender", "number of dependants", "relationship officer");
    }
}
