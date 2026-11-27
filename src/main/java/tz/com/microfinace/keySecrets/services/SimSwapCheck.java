package tz.com.microfinace.keySecrets.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * SIM-swap check before an SMS one-time code (BP-52 staff authentication; also customer sign-in). Asks the operator API
 * ({@code security.sim-swap.url}, e.g. a GSMA Open Gateway "SIM Swap check" endpoint) whether the number's SIM changed
 * within {@code security.sim-swap.max-age-hours}; if it did, no code is sent by SMS, since whoever holds the new SIM
 * would receive it. When the check is not configured, or the operator does not answer, the code is sent (fail open)
 * and the fact is logged.
 */
@Slf4j
@Component
public class SimSwapCheck {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String url;
    private final String apiKey;
    private final int maxAgeHours;

    public SimSwapCheck(@Value("${security.sim-swap.url:}") String url, @Value("${security.sim-swap.api-key:}") String apiKey,
                        @Value("${security.sim-swap.max-age-hours:72}") int maxAgeHours) {
        this.url = url;
        this.apiKey = apiKey;
        this.maxAgeHours = maxAgeHours;
    }

    /** True when the SIM behind the number was swapped recently, so SMS codes must not go to it. */
    public boolean recentlySwapped(String phone) {
        if (url == null || url.isBlank() || phone == null || phone.isBlank()) return false;
        try {
            String number = phone.startsWith("+") ? phone : "+" + phone.replaceAll("[^0-9]", "");
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("phoneNumber", number, "maxAge", maxAgeHours))));
            if (apiKey != null && !apiKey.isBlank()) b.header("Authorization", "Bearer " + apiKey);
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() >= 300) {
                log.warn("SIM-swap check answered HTTP {}; SMS code sent anyway", r.statusCode());
                return false;
            }
            JsonNode n = json.readTree(r.body());
            boolean swapped = n.path("swapped").asBoolean(false);
            if (swapped) log.warn("SIM_SWAP_DETECTED for a number ending {}: no SMS code sent", number.substring(Math.max(0, number.length() - 3)));
            return swapped;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("SIM-swap check failed ({}); SMS code sent anyway", e.getMessage());
            return false;
        }
    }
}
