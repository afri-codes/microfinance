package tz.com.microfinace.openBanking.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.openBanking.entities.ApiClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Signed webhooks to partners (API spec section 7): HMAC-SHA256 over "timestamp.body" with the client's webhook
 * secret, sent as Webhook-Timestamp and Webhook-Signature. The secret is derived from a platform key and the client
 * id, shown to the partner once at registration and never stored.
 */
@Slf4j
@Component
public class Webhooks {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String masterKey;

    public Webhooks(@Value("${openbanking.webhook-key:${OPENBANKING_WEBHOOK_KEY:development-only-webhook-key}}") String masterKey) {
        this.masterKey = masterKey;
    }

    /** The client's signing secret (shown once at registration). */
    public String secretFor(String clientId) {
        return hmac(masterKey, "webhook:" + clientId);
    }

    /** Sends the event; true when the partner answered 2xx within 10 seconds. */
    public boolean send(ApiClient client, String type, Map<String, Object> data) {
        if (client.getWebhookUrl() == null) return false;
        String body = JSON.writeValueAsString(Map.of("eventId", UUID.randomUUID().toString(), "type", type, "occurredAt", Instant.now().toString(), "data", data));
        long ts = Instant.now().getEpochSecond();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(client.getWebhookUrl())).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .header("Webhook-Timestamp", String.valueOf(ts)).header("Webhook-Signature", "sha256=" + hmac(secretFor(client.getClientId()), ts + "." + body))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            int status = http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            log.info("WEBHOOK {} to {}: {}", type, client.getClientId(), status);
            return status / 100 == 2;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("WEBHOOK {} to {} failed: {}", type, client.getClientId(), e.getMessage());
            return false;
        }
    }

    static String hmac(String key, String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
