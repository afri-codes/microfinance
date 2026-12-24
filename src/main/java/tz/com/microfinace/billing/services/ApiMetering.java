package tz.com.microfinace.billing.services;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * API metering and rate limits (BP-02 step 1, BP-46 "per-tenant rate limits, usage monitored and billed").
 * <ul>
 *   <li>Every call of an institution's user or API client is counted per day; counts are flushed to api_usage_daily
 *       every minute and billed as overage above the plan's daily allowance.</li>
 *   <li>Calls per minute are limited per institution ({@code security.rate-limit.tenant-per-minute}) and, for the
 *       public partner and callback endpoints, per client address ({@code security.rate-limit.public-per-minute});
 *       above it the caller gets HTTP 429 with Retry-After. Limits are per application instance.</li>
 * </ul>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ApiMetering implements WebMvcConfigurer {
    private final JdbcTemplate jdbc;
    private final AuthDetailsExtractor authDetailsExtractor;
    @Value("${security.rate-limit.tenant-per-minute:1200}")
    private int tenantPerMinute = 1200;
    @Value("${security.rate-limit.public-per-minute:120}")
    private int publicPerMinute = 120;

    private final Map<UUID, AtomicLong> unflushed = new ConcurrentHashMap<>();
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    record Window(long minute, AtomicLong count) {
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
                if ("OPTIONS".equals(request.getMethod())) return true;
                UUID tenant = tenant();
                String key;
                int limit;
                if (tenant != null) {
                    count(tenant);
                    key = "t:" + tenant;
                    limit = tenantPerMinute;
                } else if (request.getRequestURI().startsWith("/api/public/")) {
                    key = "ip:" + clientAddress(request);
                    limit = publicPerMinute;
                } else {
                    return true;
                }
                if (allow(key, limit, System.currentTimeMillis() / 60_000)) return true;
                log.warn("RATE_LIMITED {} {} {}", key, request.getMethod(), request.getRequestURI());
                response.setStatus(429);
                response.setHeader("Retry-After", "60");
                response.setContentType("application/json");
                response.getWriter().write("{\"status\":false,\"message\":\"Too many requests; slow down and retry after a minute\"}");
                return false;
            }
        }).addPathPatterns("/api/**");
    }

    boolean allow(String key, int limit, long minute) {
        Window w = windows.compute(key, (k, old) -> old == null || old.minute() != minute ? new Window(minute, new AtomicLong()) : old);
        return w.count().incrementAndGet() <= limit;
    }

    void count(UUID tenant) {
        unflushed.computeIfAbsent(tenant, t -> new AtomicLong()).incrementAndGet();
    }

    /** Calls counted but not yet written (so a reading taken now is complete). */
    public long pending(UUID tenant) {
        AtomicLong n = unflushed.get(tenant);
        return n == null ? 0 : n.get();
    }

    /** Not locked on purpose: each pod flushes the calls it counted itself, so every pod must run it. */
    @Scheduled(fixedDelayString = "${billing.api-metering.flush-ms:60000}")
    public void flush() {
        LocalDate today = LocalDate.now();
        for (Map.Entry<UUID, AtomicLong> e : unflushed.entrySet()) {
            long n = e.getValue().getAndSet(0);
            if (n == 0) continue;
            try {
                jdbc.update("insert into api_usage_daily (id, tenant_id, usage_date, calls) values (gen_random_uuid(), ?, ?, ?)"
                        + " on conflict (tenant_id, usage_date) do update set calls = api_usage_daily.calls + excluded.calls", e.getKey(), today, n);
            } catch (RuntimeException ex) {
                e.getValue().addAndGet(n); // try again next minute
                log.warn("API metering flush for {} failed: {}", e.getKey(), ex.getMessage());
            }
        }
        long minute = System.currentTimeMillis() / 60_000;
        windows.entrySet().removeIf(w -> w.getValue().minute() < minute - 1);
    }

    private UUID tenant() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal)) return null;
        String company = authDetailsExtractor.getCompanyId(auth);
        if (company == null || company.isBlank() || "null".equals(company)) return null;
        try {
            return UUID.fromString(company);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String clientAddress(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
    }
}
