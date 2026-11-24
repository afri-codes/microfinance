package tz.com.microfinace.fxReference.services;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.audit.services.AuditContext;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fxReference.entities.FxRate;
import tz.com.microfinace.fxReference.entities.RateSource;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;

/**
 * Daily rate load (BP-53 step 1): each configured source is read and its rates submitted as that source's quotes, so
 * two agreeing sources publish the day's rate and a disagreement waits for treasury. Off until feeds are configured:
 * {@code fx.feeds=CENTRAL_BANK=https://...,MARKET=https://...}. A feed answers JSON
 * {@code {"date":"2026-11-14","base":"USD","rates":{"TZS":2605.10,"KES":129.2}}} (1 base = rate currency; date optional).
 */
@Slf4j
@Component
public class RateFeed {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AuthContext SYSTEM = new AuthContext(null, null, null, "SYSTEM");

    private final FxService fxService;
    private final Map<RateSource, String> feeds = new EnumMap<>(RateSource.class);
    private final Set<String> currencies = new HashSet<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public RateFeed(FxService fxService, @Value("${fx.feeds:}") String feeds, @Value("${fx.feed.currencies:}") String currencies) {
        this.fxService = fxService;
        for (String entry : feeds.split(",")) {
            if (entry.isBlank()) continue;
            String[] parts = entry.trim().split("=", 2);
            RateSource source = RateSource.valueOf(parts[0].trim().toUpperCase());
            if (source == RateSource.MANUAL) throw new IllegalStateException("fx.feeds: MANUAL rates are typed in, not fed");
            this.feeds.put(source, parts[1].trim());
        }
        for (String c : currencies.split(",")) if (!c.isBlank()) this.currencies.add(c.trim().toUpperCase());
    }

    /** One line per pair and source: what was submitted and the rate's status, or why the source failed. */
    public record Result(RateSource source, String pair, BigDecimal rate, String outcome) {
    }

    @Scheduled(cron = "${fx.feed.cron:0 30 7 * * *}", zone = "${fx.feed.zone:Africa/Dar_es_Salaam}")
    @SchedulerLock(name = "fxRateFeed", lockAtMostFor = "PT30M")
    public void daily() {
        if (feeds.isEmpty()) return;
        AuditContext.asJob("FX_RATE_FEED", () -> load(LocalDate.now()).forEach(r -> log.info("FX feed {} {} {}: {}", r.source(), r.pair(), r.rate(), r.outcome())));
    }

    public boolean configured() {
        return !feeds.isEmpty();
    }

    /** Reads every feed now; a failing source is reported and the others still count. */
    public List<Result> load(LocalDate date) {
        List<Result> out = new ArrayList<>();
        for (Map.Entry<RateSource, String> feed : feeds.entrySet()) {
            JsonNode body;
            try {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(feed.getValue())).timeout(Duration.ofSeconds(20)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + r.statusCode());
                body = JSON.readTree(r.body());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                log.error("FX feed {} failed: {}", feed.getKey(), e.getMessage());
                out.add(new Result(feed.getKey(), null, null, "feed failed: " + e.getMessage()));
                continue;
            }
            out.addAll(submit(feed.getKey(), body, date));
        }
        return out;
    }

    List<Result> submit(RateSource source, JsonNode body, LocalDate date) {
        List<Result> out = new ArrayList<>();
        String base = body.path("base").asString("").toUpperCase();
        String asOf = body.path("date").asString("");
        if (!asOf.isBlank() && !LocalDate.parse(asOf).equals(date)) {
            out.add(new Result(source, null, null, "rates are for " + asOf + ", not " + date + "; skipped"));
            return out;
        }
        for (Map.Entry<String, JsonNode> e : body.path("rates").properties()) {
            String ccy = e.getKey().toUpperCase();
            if (ccy.equals(base) || (!currencies.isEmpty() && !currencies.contains(ccy) && !currencies.contains(base))) continue;
            BigDecimal rate = e.getValue().decimalValue();
            try {
                FxRate published = fxService.submit(new FxService.QuoteRequest(date, base, ccy, source, rate), SYSTEM);
                out.add(new Result(source, base + "/" + ccy, rate, published.getStatus() + " at " + published.getRate().stripTrailingZeros().toPlainString()));
            } catch (RuntimeException ex) {
                out.add(new Result(source, base + "/" + ccy, rate, "refused: " + ex.getMessage()));
            }
        }
        return out;
    }
}
