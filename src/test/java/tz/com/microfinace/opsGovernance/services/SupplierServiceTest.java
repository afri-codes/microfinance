package tz.com.microfinace.opsGovernance.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.integration.entities.ProviderRoute;
import tz.com.microfinace.integration.repositories.ProviderRouteRepository;
import tz.com.microfinace.integration.services.ProviderRouter;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SupplierServiceTest {
    private final AuthContext vendorManager = ops(), security = ops();
    private final UUID tenantA = UUID.randomUUID(), tenantB = UUID.randomUUID();
    private final Map<UUID, Supplier> suppliers = new LinkedHashMap<>();
    private final List<SupplierAssessment> assessments = new ArrayList<>();
    private final List<SupplierContract> contracts = new ArrayList<>();
    private final Map<UUID, SupplierExitTest> tests = new LinkedHashMap<>();
    private final ProviderRouter router = mock(ProviderRouter.class);
    private final ProviderRoute route = new ProviderRoute();
    private SupplierService service;

    @BeforeEach
    void setUp() {
        SupplierRepository sr = mock(SupplierRepository.class);
        when(sr.save(any())).thenAnswer(inv -> put(suppliers, inv.getArgument(0)));
        when(sr.findById(any())).thenAnswer(inv -> Optional.ofNullable(suppliers.get(inv.getArgument(0))));
        when(sr.findAllByOrderByNameAsc()).thenAnswer(inv -> new ArrayList<>(suppliers.values()));
        SupplierAssessmentRepository ar = mock(SupplierAssessmentRepository.class);
        when(ar.save(any())).thenAnswer(inv -> { assessments.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(ar.findBySupplierIdOrderByCreatedAtDesc(any())).thenAnswer(inv -> assessments.stream().filter(a -> a.getSupplierId().equals(inv.getArgument(0))).toList());
        SupplierContractRepository cr = mock(SupplierContractRepository.class);
        when(cr.save(any())).thenAnswer(inv -> { contracts.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(cr.findBySupplierIdOrderByStartsOnDesc(any())).thenAnswer(inv -> contracts.stream().filter(c -> c.getSupplierId().equals(inv.getArgument(0))).toList());
        SupplierExitTestRepository tr = mock(SupplierExitTestRepository.class);
        when(tr.save(any())).thenAnswer(inv -> put(tests, inv.getArgument(0)));
        when(tr.findById(any())).thenAnswer(inv -> Optional.ofNullable(tests.get(inv.getArgument(0))));
        when(tr.findBySupplierIdOrderByStartedAtDesc(any())).thenAnswer(inv -> tests.values().stream().filter(t -> t.getSupplierId().equals(inv.getArgument(0))).toList());
        route.setId(UUID.randomUUID());
        ProviderRouteRepository rr = mock(ProviderRouteRepository.class);
        when(rr.findByPrimarySupplierIdOrSecondarySupplierId(any(), any())).thenAnswer(inv -> inv.getArgument(0).equals(route.getPrimarySupplierId()) ? List.of(route) : List.of());
        when(rr.findById(route.getId())).thenReturn(Optional.of(route));
        service = new SupplierService(sr, ar, cr, tr, router, rr);
    }

    @Test
    void aCriticalSupplierGoesLiveOnlyAfterIndependentDueDiligenceAndAContractWithTheMandatoryClauses() {
        assertThatThrownBy(() -> service.propose(request(null), vendorManager)).hasMessageContaining("exit plan");
        Supplier s = service.propose(request("Switch to the secondary TIPS gateway within an hour"), vendorManager);
        SupplierService.AssessmentRequest dd = new SupplierService.AssessmentRequest(SupplierAssessment.Kind.DUE_DILIGENCE,
                List.of(new SupplierService.Certificate("ISO 27001", UUID.randomUUID(), LocalDate.now().plusYears(1))), null, "Audited 2025 accounts, profitable",
                true, true, "Secondary gateway; data export in ISO 20022", null, SupplierAssessment.Outcome.APPROVED, null);
        assertThatThrownBy(() -> service.assess(s.getId(), dd, vendorManager)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> service.assess(s.getId(), new SupplierService.AssessmentRequest(SupplierAssessment.Kind.DUE_DILIGENCE, List.of(), null, null, false,
                false, null, null, SupplierAssessment.Outcome.APPROVED, null), security)).hasMessageContaining("current security certificate");
        service.assess(s.getId(), dd, security);
        assertThat(s.getStatus()).isEqualTo(Supplier.Status.APPROVED);
        assertThatThrownBy(() -> service.contract(s.getId(), new SupplierService.ContractRequest("C-1", LocalDate.now(), null,
                EnumSet.of(SupplierContract.Clause.SERVICE_LEVELS), 4, "99.9%", null), vendorManager)).hasMessageContaining("AUDIT_RIGHTS");
        service.contract(s.getId(), new SupplierService.ContractRequest("C-1", LocalDate.now(), LocalDate.now().plusYears(3), SupplierService.MANDATORY, 4, "99.9%", null), vendorManager);
        assertThat(s.getStatus()).isEqualTo(Supplier.Status.ACTIVE);
        assertThat(s.getNextReviewOn()).isEqualTo(LocalDate.now().plusMonths(12));
        assertThat(service.criticalGaps(true)).singleElement().asString().contains("exit plan not tested");

        // the exit test pins the route to the secondary and passes when the secondary served the traffic
        route.setPrimarySupplierId(s.getId());
        route.setSecondaryCalls(10);
        route.setFailedCalls(2);
        SupplierExitTest t = service.startExitTest(s.getId(), new SupplierService.ExitTestRequest("Primary gateway unavailable for a day", null, null), security);
        verify(router).force(eq(route.getId()), eq(ProviderRoute.Side.SECONDARY), contains("exit test"), any());
        t.setStartedAt(LocalDateTime.now().minusMinutes(42));
        route.setSecondaryCalls(17);
        service.finishExitTest(t.getId(), new SupplierService.ExitTestRequest(null, "Payee lookups and two payouts went through the secondary", null), security);
        verify(router).restoreAuto(eq(route.getId()), any(), any());
        assertThat(t.getStatus()).isEqualTo(SupplierExitTest.Status.PASSED);
        assertThat(t.getCallsOnSecondary()).isEqualTo(7);
        assertThat(t.getMinutes()).isEqualTo(42);
        assertThat(service.criticalGaps(true)).isEmpty();
        assertThatThrownBy(() -> service.terminate(s.getId(), "x", vendorManager)).hasMessageContaining("switch its route");

        // the regulator's export: only the suppliers serving that institution
        assertThat(service.registerFor(tenantA)).singleElement().satisfies(r -> {
            assertThat(r.get("supplier")).isEqualTo("TIPS gateway");
            assertThat(r.get("incidentNotificationHours")).isEqualTo(4);
        });
        assertThat(service.registerFor(tenantB)).isEmpty();
        assertThat(SupplierService.csv(service.registerFor(tenantA))).startsWith("supplier,category").contains("TIPS gateway,PAYMENT_SCHEME");
    }

    private SupplierService.SupplierRequest request(String exitPlan) {
        return new SupplierService.SupplierRequest("TIPS gateway", Supplier.Category.PAYMENT_SCHEME, "Instant payments, confirmation of payee", "Payee names, account numbers, amounts",
                "Tanzania", "None", Supplier.Criticality.CRITICAL, "payment-rail", List.of(tenantA), "ops@tips.example", exitPlan, null);
    }

    private static <T extends BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        store.put(e.getId(), e);
        return e;
    }

    private static AuthContext ops() {
        return new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
    }
}
