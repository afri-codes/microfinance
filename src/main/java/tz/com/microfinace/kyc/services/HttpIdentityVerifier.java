package tz.com.microfinace.kyc.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.kyc.entities.CheckResult;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * National ID verification over HTTP (BP-08 step 2), e.g. NIDA through the integration hub or an eKYC aggregator.
 * Active when {@code kyc.national-id.url} is set. Request: idNumber, firstName, lastName, dateOfBirth. Expected answer:
 * {@code {"verified": true|false, "score": 0..1, "message": "..."}}; map the vendor's own format in the hub if it differs.
 */
@Component
@ConditionalOnProperty(name = "kyc.national-id.url")
public class HttpIdentityVerifier implements IdentityVerifier {
    private final KycVendorClient client;
    private final String url;
    private final String apiKey;
    private final String country;

    public HttpIdentityVerifier(KycVendorClient client, @Value("${kyc.national-id.url}") String url, @Value("${kyc.national-id.api-key:}") String apiKey,
                                @Value("${kyc.national-id.country:TZ}") String country) {
        this.client = client;
        this.url = url;
        this.apiKey = apiKey;
        this.country = country.toUpperCase(Locale.ROOT);
    }

    @Override
    public String providerName() {
        return "NATIONAL_ID_" + country;
    }

    @Override
    public boolean supports(CustomerKycView customer) {
        return customer.idNumber() != null && !customer.idNumber().isBlank() && customer.idType() != null && customer.idType().name().contains("NATIONAL");
    }

    @Override
    public Outcome verify(CustomerKycView c) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("idNumber", c.idNumber());
        body.put("firstName", c.firstName());
        body.put("lastName", c.lastName());
        body.put("dateOfBirth", c.dateOfBirth() == null ? null : c.dateOfBirth().toString());
        JsonNode r = client.post(url, apiKey, body);
        boolean verified = r.path("verified").asBoolean(false);
        BigDecimal score = r.has("score") ? new BigDecimal(r.path("score").asText("0")) : null;
        return new Outcome(verified ? CheckResult.PASSED : CheckResult.FAILED, score, r.path("message").asText(verified ? "Verified" : "Not verified"));
    }
}
