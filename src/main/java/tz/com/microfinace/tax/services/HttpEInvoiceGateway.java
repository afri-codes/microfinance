package tz.com.microfinace.tax.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.tax.entities.TaxSettings;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Sends a receipt as signed JSON to the authority's endpoint, or to the integration adapter in front of it (EFDMS takes
 * signed XML, eTIMS its VSCU/OSCU device API): POST {endpoint}/receipts with X-Signature HMAC-SHA256 under the Vault
 * secret "tax-authority". 2xx ACCEPTED or REJECTED decides; anything else is retried.
 */
@Component
@RequiredArgsConstructor
public class HttpEInvoiceGateway implements EInvoiceGateway {
    static final String PROVIDER = "tax-authority";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final IntegrationSecrets secrets;
    private final tz.com.microfinace.integration.services.ProviderRouter router;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Override
    public Result submit(UUID tenantId, TaxSettings settings, Map<String, Object> receipt) {
        if (settings.getEndpointUrl() == null || settings.getEndpointUrl().isBlank()) return new Result(false, false, null, null, null, "No endpoint set");
        try {
            String body = JSON.writeValueAsString(receipt);
            String signature = hmac(secrets.read(tenantId, PROVIDER, "sign a fiscal receipt").get("sharedSecret"), body);
            // a receipt goes to the secondary endpoint only if it never reached the first (no duplicate fiscal receipts)
            HttpResponse<String> res = router.call(PROVIDER, tenantId, settings.getEndpointUrl(), false, base -> {
                try {
                    HttpResponse<String> x = http.send(HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + "/receipts"))
                            .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                            .header("X-Taxpayer", String.valueOf(settings.getTaxpayerId())).header("X-Device", String.valueOf(settings.getDeviceId()))
                            .header("X-Signature", signature).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
                    if (x.statusCode() >= 500) throw new IllegalStateException("HTTP " + x.statusCode());
                    return x;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted", e);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e.getClass().getSimpleName() + ": " + e.getMessage(), e);
                }
            });
            if (res.statusCode() / 100 != 2) return new Result(false, false, null, null, null, "HTTP " + res.statusCode());
            Map<String, Object> out = JSON.readValue(res.body(), Map.class);
            if ("ACCEPTED".equals(out.get("status"))) {
                return new Result(true, false, str(out.get("reference")), str(out.get("verificationCode")), str(out.get("verificationUrl")), null);
            }
            if ("REJECTED".equals(out.get("status"))) return new Result(false, true, null, null, null, str(out.get("error")));
            return new Result(false, false, null, null, null, "Unexpected answer: " + res.body().substring(0, Math.min(200, res.body().length())));
        } catch (Exception e) {
            return new Result(false, false, null, null, null, e.getMessage());
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    static String hmac(String secret, String body) {
        if (secret == null || secret.isBlank()) throw new IllegalStateException("The tax-authority secret is not set");
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
