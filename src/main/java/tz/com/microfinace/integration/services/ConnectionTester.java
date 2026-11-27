package tz.com.microfinace.integration.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.integration.entities.ConnectionTestResult;
import tz.com.microfinace.integration.repositories.ConnectionTestResultRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Connection test of an integration endpoint (BP-01 step 9): DNS, TLS and an HTTP answer within the timeout. Any
 * answer below 500 means the provider is reachable (an authentication error still proves the address and certificate);
 * a server error, timeout or TLS failure does not. Every test is recorded. Callers leave the integration switched off
 * when its test fails ("a failed integration test leaves the integration disabled, not the tenant").
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConnectionTester {
    private final ConnectionTestResultRepository resultRepository;
    @Value("${integration.connection-test.timeout-seconds:8}")
    private int timeoutSeconds = 8;
    /** Off in tests and on a developer machine without network; the result is then recorded as skipped and passes. */
    @Value("${integration.connection-test.enabled:true}")
    private boolean enabled = true;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ConnectionTestResult test(UUID tenantId, String integration, String url) {
        ConnectionTestResult r = new ConnectionTestResult();
        r.setTenantId(tenantId);
        r.setIntegration(integration);
        r.setUrl(url == null ? "" : url);
        long start = System.nanoTime();
        if (!enabled) {
            r.setOk(true);
            r.setError("connection tests switched off (integration.connection-test.enabled)");
        } else if (url == null || !url.matches("https?://.+")) {
            r.setOk(false);
            r.setError("not an http(s) address");
        } else {
            try {
                HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(timeoutSeconds)).followRedirects(HttpClient.Redirect.NEVER).build();
                HttpResponse<Void> response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                        .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
                r.setHttpStatus(response.statusCode());
                r.setOk(response.statusCode() < 500);
                if (!r.isOk()) r.setError("the provider answered HTTP " + response.statusCode());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                r.setOk(false);
                r.setError("interrupted");
            } catch (Exception e) {
                r.setOk(false);
                r.setError(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            }
        }
        r.setLatencyMs((System.nanoTime() - start) / 1_000_000);
        if (!r.isOk()) log.warn("CONNECTION_TEST_FAILED {} {} for tenant {}: {}", integration, url, tenantId, r.getError());
        return resultRepository.save(r);
    }

    @Transactional(readOnly = true)
    public List<ConnectionTestResult> recent(UUID tenantId) {
        return resultRepository.findTop50ByTenantIdOrderByCreatedAtDesc(tenantId);
    }
}
