package tz.com.microfinace.integration.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.integration.entities.ProviderEvent;
import tz.com.microfinace.integration.entities.ProviderRoute;
import tz.com.microfinace.integration.repositories.ProviderEventRepository;
import tz.com.microfinace.integration.repositories.ProviderRouteRepository;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;

/**
 * Provider failover (BP-75, BP-76): integration calls go through the route of their service. A run of failures on the
 * primary switches to the secondary (a FAILOVER event and an incident for a critical supplier); after the cool-off the
 * primary is tried first again and the route switches back once it answers. A call is retried on the other side at
 * once only when that cannot duplicate anything: it is a lookup, or the request never reached the provider (connection
 * refused, timed out connecting, unknown host). A payment message that may have arrived is not sent twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderRouter {
    public static final String ALL = "ALL";

    private final ProviderRouteRepository routeRepository;
    private final ProviderEventRepository eventRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final PlatformTransactionManager transactionManager;

    /** A route switched to its secondary by itself: for the incident process (BP-74) and the supplier register (BP-76). */
    public record ProviderFailedOver(String service, String tenantScope, UUID primarySupplierId, UUID secondarySupplierId, String reason) {
    }

    public record RouteRequest(String service, UUID tenantId, String primaryUrl, String secondaryUrl, UUID primarySupplierId, UUID secondarySupplierId,
                               Integer failureThreshold, Integer retryPrimarySeconds) {
    }

    public record RouteView(ProviderRoute route, List<ProviderEvent> recentEvents) {
    }

    /**
     * @param defaultUrl the endpoint the integration is configured with (the primary when the route does not name one)
     * @param idempotent the call may be repeated safely (a lookup, an enquiry)
     * @param call       does the call against a base URL; throws when the provider fails
     */
    public <T> T call(String service, UUID tenantId, String defaultUrl, boolean idempotent, Function<String, T> call) {
        ProviderRoute route = route(service, tenantId).orElse(null);
        if (route == null) return call.apply(defaultUrl);
        String primary = route.getPrimaryUrl() != null && !route.getPrimaryUrl().isBlank() ? route.getPrimaryUrl() : defaultUrl;
        List<ProviderRoute.Side> order = order(route);
        RuntimeException last = null;
        for (int i = 0; i < order.size(); i++) {
            ProviderRoute.Side side = order.get(i);
            String url = side == ProviderRoute.Side.PRIMARY ? primary : route.getSecondaryUrl();
            if (url == null || url.isBlank()) continue;
            try {
                T result = call.apply(url);
                record(route.getId(), side, null);
                return result;
            } catch (RuntimeException e) {
                last = e;
                record(route.getId(), side, e);
                if (!(idempotent || neverArrived(e))) throw e;
                if (i < order.size() - 1) log.warn("{} {} failed on {} ({}); trying {}", service, route.getTenantScope(), side, e.getMessage(), order.get(i + 1));
            }
        }
        throw last != null ? last : new IllegalStateException(service + " has no endpoint");
    }

    /** Forced: only the pinned side. Automatic: the active side first, the other as the fallback; the primary is probed again after the cool-off. */
    static List<ProviderRoute.Side> order(ProviderRoute r) {
        if (r.getMode() == ProviderRoute.Mode.FORCED) return List.of(r.getActive());
        if (r.getActive() == ProviderRoute.Side.PRIMARY) return List.of(ProviderRoute.Side.PRIMARY, ProviderRoute.Side.SECONDARY);
        boolean probe = r.getSwitchedAt() == null || r.getSwitchedAt().plusSeconds(r.getRetryPrimarySeconds()).isBefore(LocalDateTime.now());
        return probe ? List.of(ProviderRoute.Side.PRIMARY, ProviderRoute.Side.SECONDARY) : List.of(ProviderRoute.Side.SECONDARY, ProviderRoute.Side.PRIMARY);
    }

    static boolean neverArrived(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException || t instanceof UnknownHostException) return true;
        }
        return false;
    }

    /** The outcome of one attempt, in its own transaction: a rollback of the caller's work does not hide a provider failure. */
    private void record(UUID routeId, ProviderRoute.Side side, RuntimeException failure) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(s -> {
            ProviderRoute r = routeRepository.findById(routeId).orElseThrow();
            if (failure == null) {
                if (side == ProviderRoute.Side.PRIMARY) r.setPrimaryCalls(r.getPrimaryCalls() + 1);
                else r.setSecondaryCalls(r.getSecondaryCalls() + 1);
                if (side == r.getActive()) r.setConsecutiveFailures(0);
                if (r.getMode() == ProviderRoute.Mode.AUTO && r.getActive() == ProviderRoute.Side.SECONDARY && side == ProviderRoute.Side.PRIMARY) {
                    switchTo(r, ProviderRoute.Side.PRIMARY, ProviderEvent.Kind.FAILBACK, "the primary answers again");
                }
            } else {
                r.setFailedCalls(r.getFailedCalls() + 1);
                r.setLastError(trim(side + ": " + failure.getMessage()));
                event(r, ProviderEvent.Kind.FAILURE, side, failure.getMessage());
                if (side == r.getActive()) {
                    r.setConsecutiveFailures(r.getConsecutiveFailures() + 1);
                    if (r.getMode() == ProviderRoute.Mode.AUTO && side == ProviderRoute.Side.PRIMARY && r.getConsecutiveFailures() >= r.getFailureThreshold()) {
                        switchTo(r, ProviderRoute.Side.SECONDARY, ProviderEvent.Kind.FAILOVER, r.getConsecutiveFailures() + " failures in a row: " + failure.getMessage());
                        eventPublisher.publishEvent(new ProviderFailedOver(r.getService(), r.getTenantScope(), r.getPrimarySupplierId(), r.getSecondarySupplierId(), r.getSwitchReason()));
                    }
                } else if (r.getActive() == ProviderRoute.Side.SECONDARY && side == ProviderRoute.Side.PRIMARY) {
                    r.setSwitchedAt(LocalDateTime.now()); // the probe failed: wait another cool-off
                }
            }
            routeRepository.save(r);
        });
    }

    private void switchTo(ProviderRoute r, ProviderRoute.Side side, ProviderEvent.Kind kind, String reason) {
        r.setActive(side);
        r.setConsecutiveFailures(0);
        r.setSwitchedAt(LocalDateTime.now());
        r.setSwitchReason(trim(reason));
        event(r, kind, side, reason);
        log.warn("PROVIDER_{} {} {} -> {}: {}", kind, r.getService(), r.getTenantScope(), side, reason);
    }

    private void event(ProviderRoute r, ProviderEvent.Kind kind, ProviderRoute.Side side, String detail) {
        ProviderEvent e = new ProviderEvent();
        e.setRouteId(r.getId());
        e.setKind(kind);
        e.setSide(side);
        e.setDetail(trim(detail));
        eventRepository.save(e);
    }

    @Transactional(readOnly = true)
    public Optional<ProviderRoute> route(String service, UUID tenantId) {
        if (tenantId != null) {
            Optional<ProviderRoute> own = routeRepository.findByServiceAndTenantScope(service, tenantId.toString());
            if (own.isPresent()) return own;
        }
        return routeRepository.findByServiceAndTenantScope(service, ALL);
    }

    // ---------------------------------------------------------------- administration (platform)

    @Transactional
    public ProviderRoute save(RouteRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        if (r == null || r.service() == null || !Set.of("credit-bureau", "payment-rail", "tax-authority").contains(r.service())) {
            throw new AfriException("Service credit-bureau, payment-rail or tax-authority", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.secondaryUrl() == null || !r.secondaryUrl().matches("https?://.+")) throw new AfriException("Give the secondary provider's URL", ResponseEnum.VALIDATION_ERROR);
        String scope = r.tenantId() == null ? ALL : r.tenantId().toString();
        ProviderRoute route = routeRepository.findByServiceAndTenantScope(r.service(), scope).orElseGet(ProviderRoute::new);
        route.setService(r.service());
        route.setTenantScope(scope);
        route.setPrimaryUrl(r.primaryUrl() == null || r.primaryUrl().isBlank() ? null : r.primaryUrl().trim());
        route.setSecondaryUrl(r.secondaryUrl().trim());
        route.setPrimarySupplierId(r.primarySupplierId());
        route.setSecondarySupplierId(r.secondarySupplierId());
        if (r.failureThreshold() != null) route.setFailureThreshold(Math.max(1, r.failureThreshold()));
        if (r.retryPrimarySeconds() != null) route.setRetryPrimarySeconds(Math.max(10, r.retryPrimarySeconds()));
        route.setCreatedBy(ctx.userId());
        return routeRepository.save(route);
    }

    /** Pins the route to one side (an exit test, planned maintenance); automatic failover is off until restored. */
    @Transactional
    public ProviderRoute force(UUID id, ProviderRoute.Side side, String reason, AuthContext ctx) {
        requirePlatform(ctx);
        if (side == null || reason == null || reason.isBlank()) throw new AfriException("Give the side and the reason", ResponseEnum.VALIDATION_ERROR);
        ProviderRoute r = routeRepository.findById(id).orElseThrow(() -> new AfriException("Route not found", ResponseEnum.NOT_FOUND));
        r.setMode(ProviderRoute.Mode.FORCED);
        switchTo(r, side, ProviderEvent.Kind.FORCED, reason.trim() + " (" + ctx.userId() + ")");
        return routeRepository.save(r);
    }

    @Transactional
    public ProviderRoute restoreAuto(UUID id, String reason, AuthContext ctx) {
        requirePlatform(ctx);
        ProviderRoute r = routeRepository.findById(id).orElseThrow(() -> new AfriException("Route not found", ResponseEnum.NOT_FOUND));
        r.setMode(ProviderRoute.Mode.AUTO);
        switchTo(r, ProviderRoute.Side.PRIMARY, ProviderEvent.Kind.AUTO_RESTORED, (reason == null ? "automatic failover on" : reason.trim()) + " (" + ctx.userId() + ")");
        return routeRepository.save(r);
    }

    @Transactional(readOnly = true)
    public List<RouteView> routes(AuthContext ctx) {
        requirePlatform(ctx);
        return routeRepository.findAllByOrderByServiceAscTenantScopeAsc().stream()
                .map(r -> new RouteView(r, eventRepository.findTop100ByRouteIdOrderByCreatedAtDesc(r.getId()).stream().limit(20).toList())).toList();
    }

    @Transactional(readOnly = true)
    public RouteView get(UUID id) {
        ProviderRoute r = routeRepository.findById(id).orElseThrow(() -> new AfriException("Route not found", ResponseEnum.NOT_FOUND));
        return new RouteView(r, eventRepository.findTop100ByRouteIdOrderByCreatedAtDesc(r.getId()));
    }

    private static void requirePlatform(AuthContext ctx) {
        if (ctx.tenantId() != null) throw new AfriException("Provider routes are run by the platform operator", ResponseEnum.FORBIDDEN);
    }

    private static String trim(String s) {
        return s == null ? null : s.length() > 500 ? s.substring(0, 500) : s;
    }
}
