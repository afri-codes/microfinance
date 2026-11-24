package tz.com.microfinace.payment.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.payment.entities.RailSettings;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/** ISO 20022 over HTTPS (bank host-to-host or a scheme gateway): GET {url}/payee, POST {url}/pacs008 with an X-Signature header. */
@Slf4j
@Component
@lombok.RequiredArgsConstructor
public class HttpPaymentRail implements PaymentRail {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final tz.com.microfinace.integration.services.ProviderRouter router;

    @Override
    public Optional<String> payeeName(RailSettings rail, String account, String agent) {
        try {
            HttpResponse<String> r = router.call("payment-rail", rail.getTenantId(), rail.getEndpointUrl(), true, base -> exchange(HttpRequest.newBuilder(URI.create(base
                    + "/payee?account=" + URLEncoder.encode(account, StandardCharsets.UTF_8) + "&agent=" + URLEncoder.encode(agent, StandardCharsets.UTF_8)))
                    .timeout(Duration.ofSeconds(10)).GET().build()));
            if (r.statusCode() != 200) return Optional.empty();
            Object name = JSON.readValue(r.body(), Map.class).get("name");
            return name == null ? Optional.empty() : Optional.of(name.toString());
        } catch (Exception e) {
            log.warn("Payee lookup on {} failed: {}", rail.getScheme(), e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public String send(RailSettings rail, String pacs008, String signature) {
        // not repeated on the other gateway unless it never reached the first: a payment is never sent twice
        HttpResponse<String> r = router.call("payment-rail", rail.getTenantId(), rail.getEndpointUrl(), false, base -> exchange(HttpRequest.newBuilder(URI.create(base + "/pacs008"))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/xml").header("X-Signature", signature)
                .POST(HttpRequest.BodyPublishers.ofString(pacs008)).build()));
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("the scheme answered " + r.statusCode());
        return r.body();
    }

    /** One HTTP exchange; a 5xx or no answer is the provider failing (for the route), anything else is an answer. */
    private HttpResponse<String> exchange(HttpRequest req) {
        try {
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() >= 500) throw new IllegalStateException("the scheme answered " + r.statusCode());
            return r;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("could not reach the scheme: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        }
    }
}
