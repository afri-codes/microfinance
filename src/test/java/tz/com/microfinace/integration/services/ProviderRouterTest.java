package tz.com.microfinace.integration.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.integration.entities.ProviderEvent;
import tz.com.microfinace.integration.entities.ProviderRoute;
import tz.com.microfinace.integration.repositories.ProviderEventRepository;
import tz.com.microfinace.integration.repositories.ProviderRouteRepository;

import java.net.ConnectException;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProviderRouterTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
    private final Map<UUID, ProviderRoute> routes = new HashMap<>();
    private final List<ProviderEvent> events = new ArrayList<>();
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final List<String> calls = new ArrayList<>();
    private ProviderRouter router;
    private ProviderRoute route;

    @BeforeEach
    void setUp() {
        ProviderRouteRepository rr = mock(ProviderRouteRepository.class);
        when(rr.save(any())).thenAnswer(inv -> {
            ProviderRoute r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            routes.put(r.getId(), r);
            return r;
        });
        when(rr.findById(any())).thenAnswer(inv -> Optional.ofNullable(routes.get(inv.getArgument(0))));
        when(rr.findByServiceAndTenantScope(any(), any())).thenAnswer(inv -> routes.values().stream()
                .filter(r -> r.getService().equals(inv.getArgument(0)) && r.getTenantScope().equals(inv.getArgument(1))).findFirst());
        ProviderEventRepository er = mock(ProviderEventRepository.class);
        when(er.save(any())).thenAnswer(inv -> { events.add(inv.getArgument(0)); return inv.getArgument(0); });
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        router = new ProviderRouter(rr, er, publisher, tm);
        route = router.save(new ProviderRouter.RouteRequest("payment-rail", tenantId, null, "http://secondary", null, null, 2, 60), ops);
    }

    @Test
    void withoutARouteTheConfiguredEndpointIsUsed() {
        String used = router.call("credit-bureau", tenantId, "http://bureau", true, url -> url);
        assertThat(used).isEqualTo("http://bureau");
    }

    @Test
    void aPaymentThatMayHaveArrivedIsNotSentAgainButOneThatNeverReachedThePrimaryIs() {
        // a timeout after sending: not repeated on the other gateway
        assertThatThrownBy(() -> router.call("payment-rail", tenantId, "http://primary", false, url -> {
            calls.add(url);
            throw new IllegalStateException("timed out waiting for the answer");
        })).hasMessageContaining("timed out");
        assertThat(calls).containsExactly("http://primary");
        // connection refused: it never arrived, so the secondary takes it at once
        calls.clear();
        String r = router.call("payment-rail", tenantId, "http://primary", false, url -> {
            calls.add(url);
            if (url.contains("primary")) throw new IllegalStateException("could not reach the scheme", new ConnectException("refused"));
            return "ACSC";
        });
        assertThat(r).isEqualTo("ACSC");
        assertThat(calls).containsExactly("http://primary", "http://secondary");
        assertThat(route.getActive()).as("two failures in a row: failed over").isEqualTo(ProviderRoute.Side.SECONDARY);
        assertThat(events).extracting(ProviderEvent::getKind).contains(ProviderEvent.Kind.FAILOVER);
        verify(publisher).publishEvent(any(ProviderRouter.ProviderFailedOver.class));
    }

    @Test
    void afterTheCoolOffThePrimaryIsTriedAgainAndTheRouteFailsBack() {
        for (int i = 0; i < 2; i++) {
            router.call("payment-rail", tenantId, "http://primary", true, url -> {
                if (url.contains("primary")) throw new IllegalStateException("HTTP 503");
                return "ok";
            });
        }
        assertThat(route.getActive()).isEqualTo(ProviderRoute.Side.SECONDARY);
        calls.clear();
        router.call("payment-rail", tenantId, "http://primary", true, url -> { calls.add(url); return "ok"; });
        assertThat(calls).as("within the cool-off: the secondary only").containsExactly("http://secondary");
        route.setSwitchedAt(LocalDateTime.now().minusMinutes(5));
        calls.clear();
        router.call("payment-rail", tenantId, "http://primary", true, url -> { calls.add(url); return "ok"; });
        assertThat(calls).containsExactly("http://primary");
        assertThat(route.getActive()).isEqualTo(ProviderRoute.Side.PRIMARY);
        assertThat(events).extracting(ProviderEvent::getKind).contains(ProviderEvent.Kind.FAILBACK);
    }

    @Test
    void aPinnedRouteUsesOnlyItsSideUntilRestored() {
        router.force(route.getId(), ProviderRoute.Side.SECONDARY, "exit test", ops);
        assertThatThrownBy(() -> router.call("payment-rail", tenantId, "http://primary", true, url -> {
            calls.add(url);
            throw new IllegalStateException("HTTP 503");
        })).hasMessage("HTTP 503");
        assertThat(calls).containsExactly("http://secondary");
        router.restoreAuto(route.getId(), null, ops);
        assertThat(route.getMode()).isEqualTo(ProviderRoute.Mode.AUTO);
        assertThat(route.getActive()).isEqualTo(ProviderRoute.Side.PRIMARY);
        assertThatThrownBy(() -> router.force(route.getId(), ProviderRoute.Side.PRIMARY, "x", new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN")))
                .hasMessageContaining("platform operator");
    }
}
