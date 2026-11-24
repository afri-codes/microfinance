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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HashiCorp Vault (or OpenBao) over its HTTP API (BP-52, MF-DEV-06 4.4): the Transit engine wraps the tenants' data
 * keys so the master key never leaves Vault, and KV v2 holds integration secrets. Authenticates with a token (local
 * development) or, as in production, with the pod's Kubernetes service account; logs in again when the token expires.
 */
@Slf4j
@Component
public class VaultClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Value("${security.vault.enabled:false}")
    private boolean enabled;
    @Value("${security.vault.address:http://127.0.0.1:8200}")
    private String address;
    /** token or kubernetes */
    @Value("${security.vault.auth:token}")
    private String auth;
    @Value("${security.vault.token:}")
    private String configuredToken;
    @Value("${security.vault.kubernetes.role:microfinance}")
    private String kubernetesRole;
    @Value("${security.vault.kubernetes.jwt-path:/var/run/secrets/kubernetes.io/serviceaccount/token}")
    private String kubernetesJwtPath;
    @Value("${security.vault.transit.mount:transit}")
    private String transitMount;
    @Value("${security.vault.transit.key:mf-master}")
    private String transitKey;
    @Value("${security.vault.kv.mount:secret}")
    private String kvMount;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile String token;

    public boolean enabled() {
        return enabled;
    }

    /** Names the master key in DataKey.masterKeyId, e.g. vault:transit/mf-master. */
    public String masterKeyId() {
        return "vault:" + transitMount + "/" + transitKey;
    }

    // ---------------------------------------------------------------- Transit (envelope encryption)

    /** Encrypts with the master key derived for this context (the tenant), so a wrapped key opens only for its tenant. */
    public String encrypt(byte[] plaintext, String context) {
        return call("POST", "/v1/" + transitMount + "/encrypt/" + transitKey, Map.of("plaintext", b64(plaintext), "context", b64(context)))
                .path("data").path("ciphertext").asString();
    }

    public byte[] decrypt(String ciphertext, String context) {
        return Base64.getDecoder().decode(call("POST", "/v1/" + transitMount + "/decrypt/" + transitKey,
                Map.of("ciphertext", ciphertext, "context", b64(context))).path("data").path("plaintext").asString());
    }

    /** Re-encrypts under the latest version of the master key inside Vault; the data key is never returned. */
    public String rewrap(String ciphertext, String context) {
        return call("POST", "/v1/" + transitMount + "/rewrap/" + transitKey, Map.of("ciphertext", ciphertext, "context", b64(context)))
                .path("data").path("ciphertext").asString();
    }

    public int latestVersion() {
        return call("GET", "/v1/" + transitMount + "/keys/" + transitKey, null).path("data").path("latest_version").asInt();
    }

    // ---------------------------------------------------------------- Transit (document signing keys)

    /** Creates a non-exportable ECDSA P-256 signing key, if it does not exist yet. */
    public void createSigningKey(String key) {
        if (callOrNull("GET", "/v1/" + transitMount + "/keys/" + key) != null) return;
        call("POST", "/v1/" + transitMount + "/keys/" + key, Map.of("type", "ecdsa-p256", "exportable", false));
    }

    /** The key's latest public key, PEM. */
    public String signingPublicKey(String key) {
        JsonNode k = call("GET", "/v1/" + transitMount + "/keys/" + key, null).path("data");
        return k.path("keys").path(String.valueOf(k.path("latest_version").asInt())).path("public_key").asString();
    }

    /** Signs the SHA-256 digest of data inside Vault; returns the DER (ASN.1) ECDSA signature. */
    public byte[] sign(String key, byte[] data) {
        String sig = call("POST", "/v1/" + transitMount + "/sign/" + key + "/sha2-256",
                Map.of("input", b64(data), "marshaling_algorithm", "asn1")).path("data").path("signature").asString();
        return Base64.getDecoder().decode(sig.substring(sig.lastIndexOf(':') + 1)); // "vault:v1:<base64>"
    }

    // ---------------------------------------------------------------- KV v2 (integration secrets)

    /** Writes a new version of the secret; returns its version number. */
    public int kvPut(String path, Map<String, String> values) {
        return call("POST", "/v1/" + kvMount + "/data/" + path, Map.of("data", values)).path("data").path("version").asInt();
    }

    /** The current values, or null when there is no such secret. */
    public Map<String, String> kvGet(String path) {
        JsonNode node = callOrNull("GET", "/v1/" + kvMount + "/data/" + path);
        if (node == null) return null;
        Map<String, String> out = new LinkedHashMap<>();
        node.path("data").path("data").properties().forEach(e -> out.put(e.getKey(), e.getValue().asString()));
        return out;
    }

    /** Version, dates and field names only; never the values. */
    public JsonNode kvMetadata(String path) {
        return callOrNull("GET", "/v1/" + kvMount + "/metadata/" + path);
    }

    // ---------------------------------------------------------------- HTTP

    private JsonNode callOrNull(String method, String path) {
        try {
            return call(method, path, null);
        } catch (VaultException e) {
            if (e.status == 404) return null;
            throw e;
        }
    }

    private JsonNode call(String method, String path, Object body) {
        if (!enabled) throw new IllegalStateException("Vault is not enabled (security.vault.enabled)");
        HttpResponse<String> r = send(method, path, body, token());
        if (r.statusCode() == 403 && "kubernetes".equals(auth)) {
            token = null; // expired: log in again once
            r = send(method, path, body, token());
        }
        if (r.statusCode() >= 300) throw new VaultException(r.statusCode(), method + " " + path + " -> " + r.statusCode() + " " + errors(r.body()));
        return r.body() == null || r.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(r.body());
    }

    private HttpResponse<String> send(String method, String path, Object body, String withToken) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(address + path)).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json");
            if (withToken != null) b.header("X-Vault-Token", withToken);
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException e) {
            throw new VaultException(0, "Vault is unreachable at " + address + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VaultException(0, "Interrupted calling Vault");
        }
    }

    private String token() {
        if (token != null) return token;
        if ("kubernetes".equals(auth)) {
            try {
                String jwt = Files.readString(Path.of(kubernetesJwtPath)).trim();
                HttpResponse<String> r = send("POST", "/v1/auth/kubernetes/login", Map.of("role", kubernetesRole, "jwt", jwt), null);
                if (r.statusCode() >= 300) throw new VaultException(r.statusCode(), "Kubernetes login refused: " + errors(r.body()));
                token = JSON.readTree(r.body()).path("auth").path("client_token").asString();
                log.info("Signed in to Vault with the Kubernetes service account (role {})", kubernetesRole);
            } catch (java.io.IOException e) {
                throw new VaultException(0, "Cannot read the service account token at " + kubernetesJwtPath);
            }
        } else {
            if (configuredToken == null || configuredToken.isBlank()) throw new VaultException(0, "security.vault.token is not set");
            token = configuredToken;
        }
        return token;
    }

    private static String errors(String body) {
        try {
            return JSON.readTree(body).path("errors").toString();
        } catch (RuntimeException e) {
            return body == null ? "" : body;
        }
    }

    private static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    private static String b64(String s) {
        return b64(s.getBytes(StandardCharsets.UTF_8));
    }

    public static class VaultException extends RuntimeException {
        final int status;

        VaultException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
