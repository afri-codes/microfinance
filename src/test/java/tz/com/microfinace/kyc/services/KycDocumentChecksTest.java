package tz.com.microfinace.kyc.services;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.kyc.entities.CheckResult;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class KycDocumentChecksTest {
    private final CustomerKycView typed = new CustomerKycView(UUID.randomUUID(), UUID.randomUUID(), "C-1", CustomerType.INDIVIDUAL, CustomerStatus.PENDING_KYC,
            "Asha Juma", "Asha", null, "Juma", null, LocalDate.of(1990, 4, 2), IdType.NATIONAL_ID, "19900402-12345-00001-21", "+255712345678",
            null, null, Set.of());

    @Test
    void sameDataReadOffTheDocumentPassesWhateverItsCaseAccentsOrDashes() {
        var fields = JsonMapper.builder().build().readTree("{\"idNumber\":\"199004021234500001 21\",\"firstName\":\"ASHA\",\"lastName\":\"Júma\",\"dateOfBirth\":\"1990-04-02\"}");
        assertThat(KycDocumentChecks.compare(fields, typed).result()).isEqualTo(CheckResult.PASSED);
    }

    @Test
    void differencesAreNamed() {
        var fields = JsonMapper.builder().build().readTree("{\"idNumber\":\"19900402-12345-00009-21\",\"firstName\":\"Asha\",\"lastName\":\"Juma\",\"dateOfBirth\":\"1991-04-02\"}");
        var check = KycDocumentChecks.compare(fields, typed);
        assertThat(check.result()).isEqualTo(CheckResult.FAILED);
        assertThat(check.note()).contains("ID number", "date of birth").doesNotContain("first name");
    }
}
