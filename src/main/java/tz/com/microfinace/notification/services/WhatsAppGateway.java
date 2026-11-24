package tz.com.microfinace.notification.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * WhatsApp Business messages through a provider's HTTP API (BP-44). Off until {@code notification.whatsapp.url} is set;
 * posts {@code {to, type: "text", text: {body}}} to {@code <url>/messages} with the bearer token
 * {@code notification.whatsapp.token}. A failure is reported to the caller, which falls back to SMS.
 */
@Slf4j
@Component
public class WhatsAppGateway {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Value("${notification.whatsapp.url:}")
    private String url;
    @Value("${notification.whatsapp.token:${NOTIFICATION_WHATSAPP_TOKEN:}}")
    private String token;

    public boolean configured() {
        return url != null && !url.isBlank();
    }

    /** @return the provider's message id */
    public String send(String phone, String body) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url.replaceAll("/+$", "") + "/messages")).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + (token == null ? "" : token))
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("to", phone, "type", "text", "text", Map.of("body", body))))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) throw new IllegalStateException("WhatsApp provider answered HTTP " + r.statusCode());
            return JSON.readTree(r.body()).path("id").asString(null);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }
}
