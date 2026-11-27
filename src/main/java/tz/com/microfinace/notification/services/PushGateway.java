package tz.com.microfinace.notification.services;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * Push notifications to the customer app through Firebase Cloud Messaging HTTP v1 (BP-44 "push" channel). Configured
 * with the Firebase service account JSON file ({@code notification.push.fcm.service-account-file}); the service signs a
 * short assertion with the account's key, exchanges it for an access token (cached), and sends one message per device.
 */
@Slf4j
@Component
public class PushGateway {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String serviceAccountFile;
    private JsonNode account;
    private String token;
    private Instant tokenExpires = Instant.EPOCH;

    public PushGateway(@Value("${notification.push.fcm.service-account-file:}") String serviceAccountFile) {
        this.serviceAccountFile = serviceAccountFile;
    }

    public boolean configured() {
        return serviceAccountFile != null && !serviceAccountFile.isBlank() && Files.isReadable(Path.of(serviceAccountFile));
    }

    /** Sends; false when the device token is no longer valid (the app was removed), so the device can be switched off. */
    public boolean send(String deviceToken, String title, String body) {
        try {
            Map<String, Object> message = Map.of("message", Map.of("token", deviceToken, "notification", Map.of("title", title, "body", body)));
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("https://fcm.googleapis.com/v1/projects/" + account().path("project_id").asText()
                            + "/messages:send")).timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + accessToken())
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 404 || r.statusCode() == 400 && r.body().contains("UNREGISTERED")) return false;
            if (r.statusCode() >= 300) throw new IllegalStateException("FCM answered HTTP " + r.statusCode() + ": " + r.body());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    private synchronized JsonNode account() throws Exception {
        if (account == null) account = json.readTree(Files.readString(Path.of(serviceAccountFile)));
        return account;
    }

    private synchronized String accessToken() throws Exception {
        if (token != null && Instant.now().isBefore(tokenExpires.minusSeconds(120))) return token;
        JsonNode a = account();
        String pem = a.path("private_key").asText().replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        RSAPrivateKey key = (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        String tokenUri = a.path("token_uri").asText("https://oauth2.googleapis.com/token");
        String assertion = JWT.create().withIssuer(a.path("client_email").asText()).withAudience(tokenUri)
                .withClaim("scope", "https://www.googleapis.com/auth/firebase.messaging").withIssuedAt(Instant.now())
                .withExpiresAt(Instant.now().plusSeconds(3600)).sign(Algorithm.RSA256(null, key));
        String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8) + "&assertion=" + assertion;
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(tokenUri)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() >= 300) throw new IllegalStateException("Google token endpoint answered HTTP " + r.statusCode());
        JsonNode t = json.readTree(r.body());
        token = t.path("access_token").asText();
        tokenExpires = Instant.now().plusSeconds(t.path("expires_in").asLong(3600));
        return token;
    }
}
