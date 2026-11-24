package tz.com.microfinace.compliance.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.compliance.entities.AmlAlert;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.IdType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GoAmlWriterTest {

    @Test
    void aKenyanInstitutionsReportCarriesKenyaAsTheCountry() {
        AmlAlert t = new AmlAlert();
        t.setAlertNo("AML-1");
        t.setTransactionRef("TX-1");
        t.setTransactionType("DEPOSIT");
        t.setChannel("CASH");
        t.setAmount(new BigDecimal("1500000"));
        t.setAmountBase(new BigDecimal("1500000"));
        t.setCurrency("KES");
        t.setScenarioCodes("LARGE_CASH");
        t.setCreatedAt(LocalDateTime.of(2026, 11, 17, 10, 0));
        CustomerKycView c = new CustomerKycView(UUID.randomUUID(), UUID.randomUUID(), "C-1", CustomerType.INDIVIDUAL, null, "Wanjiku Kamau",
                "Wanjiku", null, "Kamau", null, LocalDate.of(1990, 1, 1), IdType.NATIONAL_ID, "12345678", "+254712000000", null, null, Set.of());

        String xml = GoAmlWriter.write(new GoAmlWriter.Report("FRC-1", "STR-1", "CASE-1", LocalDateTime.of(2026, 11, 17, 12, 0), "KES", "KE",
                "Cash far above the customer's profile", null, "officer", c, List.of(t)));

        assertThat(xml).contains("<to_country>KE</to_country>").contains("<issue_country>KE</issue_country>")
                .contains("<currency_code_local>KES</currency_code_local>").doesNotContain(">TZ<");
    }
}
