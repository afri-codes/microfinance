package tz.com.microfinace.compliance.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.compliance.dto.AmlDtos;
import tz.com.microfinace.compliance.entities.*;
import tz.com.microfinace.compliance.repositories.*;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AmlServiceTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext mlro = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    private final AmlSettingsRepository settingsRepository = mock(AmlSettingsRepository.class);
    private final AmlEventRepository eventRepository = mock(AmlEventRepository.class);
    private final AmlAlertRepository alertRepository = mock(AmlAlertRepository.class);
    private final AmlCaseRepository caseRepository = mock(AmlCaseRepository.class);
    private final StrReportRepository strRepository = mock(StrReportRepository.class);
    private final MonitoredCustomerRepository monitoredRepository = mock(MonitoredCustomerRepository.class);
    private final CustomerRiskDirectory riskDirectory = mock(CustomerRiskDirectory.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private final TenantService tenantService = mock(TenantService.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final AuditWriter auditWriter = mock(AuditWriter.class);

    private final Map<UUID, AmlEvent> events = new LinkedHashMap<>();
    private final Map<UUID, AmlAlert> alerts = new LinkedHashMap<>();
    private final Map<UUID, AmlCase> cases = new LinkedHashMap<>();
    private final Map<UUID, StrReport> reports = new LinkedHashMap<>();
    private AmlMonitorService monitor;
    private AmlService service;

    @BeforeEach
    void setUp() {
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
        TenantSettingsDto ts = new TenantSettingsDto();
        ts.setBaseCurrency("TZS");
        when(tenantService.getSettings(tenantId)).thenReturn(ts);
        TenantResponse tenant = new TenantResponse();
        tenant.setCountryCode("TZ");
        when(tenantService.getTenant(tenantId)).thenReturn(tenant);
        when(riskDirectory.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, false, false));
        store(eventRepository, events);
        store(alertRepository, alerts);
        store(caseRepository, cases);
        store(strRepository, reports);
        when(eventRepository.findByTenantIdAndReference(eq(tenantId), any())).thenAnswer(inv -> events.values().stream()
                .filter(e -> e.getReference().equals(inv.getArgument(1))).toList());
        when(eventRepository.findByTenantIdAndCustomerIdAndOccurredAtAfter(eq(tenantId), eq(customerId), any())).thenAnswer(inv -> events.values().stream()
                .filter(e -> e.getOccurredAt().isAfter(inv.getArgument(2))).toList());
        when(eventRepository.findByTenantIdAndCustomerIdAndOccurredAtBetweenOrderByOccurredAt(eq(tenantId), eq(customerId), any(), any()))
                .thenAnswer(inv -> new ArrayList<>(events.values()));
        when(alertRepository.findFirstByTenantIdAndTransactionRefOrderByCreatedAtDesc(eq(tenantId), any())).thenAnswer(inv -> alerts.values().stream()
                .filter(a -> a.getTransactionRef().equals(inv.getArgument(1))).findFirst());
        when(alertRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(alerts.get(inv.getArgument(0))));
        when(alertRepository.findByCaseIdOrderByCreatedAt(any())).thenAnswer(inv -> alerts.values().stream()
                .filter(a -> inv.getArgument(0).equals(a.getCaseId())).toList());
        when(caseRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(cases.get(inv.getArgument(0))));
        when(caseRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(cases.get(inv.getArgument(0))));
        when(caseRepository.findFirstByTenantIdAndCustomerIdAndStatusIn(eq(tenantId), eq(customerId), any())).thenAnswer(inv -> cases.values().stream()
                .filter(c -> ((Collection<?>) inv.getArgument(2)).contains(c.getStatus())).findFirst());
        when(strRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(reports.get(inv.getArgument(0))));
        when(strRepository.findByCaseIdOrderByCreatedAt(any())).thenAnswer(inv -> reports.values().stream()
                .filter(r -> r.getCaseId().equals(inv.getArgument(0))).toList());
        when(customerService.getForKyc(tenantId, customerId)).thenReturn(new CustomerKycView(customerId, tenantId, "CU-1", null, null, "Asha Juma",
                "Asha", null, "Juma", null, LocalDate.of(1990, 1, 1), null, "19900101-11111-00001-1", "+255712000001", null, null, Set.of()));
        monitor = new AmlMonitorService(settingsRepository, eventRepository, alertRepository, monitoredRepository, riskDirectory, mock(FxRates.class), tenantService);
        service = new AmlService(settingsRepository, eventRepository, alertRepository, caseRepository, strRepository, monitoredRepository, riskDirectory,
                customerService, tenantService, eventPublisher, auditWriter);
    }

    @Test
    void aHeldPaymentGetsTheSameAnswerUntilReleasedAndTheReleaseIsAnnounced() {
        when(riskDirectory.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, true, false));
        TransactionMonitor.Decision first = monitor.check(withdrawal("W-1", "250000"));
        assertThat(first.outcome()).isEqualTo(AmlOutcome.HOLD);
        AmlAlert alert = alerts.get(first.alertId());
        assertThat(alert.getHoldState()).isEqualTo(HoldState.HELD);
        assertThat(alert.getDueAt()).isAfter(LocalDateTime.now().plusMinutes(100)); // 2-hour SLA
        assertThat(monitor.check(withdrawal("W-1", "250000")).outcome()).as("asked again").isEqualTo(AmlOutcome.HOLD);
        assertThat(events).hasSize(1);

        assertThatThrownBy(() -> service.decide(alert.getId(), new AmlDtos.DecisionRequest(AmlDtos.Action.RELEASE, " "), officer)).hasMessageContaining("reason");
        service.decide(alert.getId(), new AmlDtos.DecisionRequest(AmlDtos.Action.RELEASE, "Name match is a different person (DOB differs)"), officer);

        verify(eventPublisher).publishEvent(new AmlHoldDecided(tenantId, "SAVINGS_WITHDRAWAL:W-1", true, alert.getId(), officer.userId()));
        assertThat(alert.getStatus()).isEqualTo(AlertStatus.CLEARED);
        assertThat(monitor.check(withdrawal("W-1", "250000")).outcome()).isEqualTo(AmlOutcome.ALLOW);
    }

    @Test
    void aBlockedPaymentOpensACaseThatClosesWithFourEyesAfterTheStrIsFiled() {
        when(riskDirectory.risk(tenantId, customerId)).thenReturn(new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, true, false));
        AmlAlert alert = alerts.get(monitor.check(withdrawal("W-2", "3000000")).alertId());

        AmlDtos.AlertView blocked = service.decide(alert.getId(), new AmlDtos.DecisionRequest(AmlDtos.Action.BLOCK, "Customer could not explain the funds"), officer);
        assertThat(alert.getHoldState()).isEqualTo(HoldState.BLOCKED);
        assertThat(alert.getStatus()).isEqualTo(AlertStatus.ESCALATED);
        verify(eventPublisher).publishEvent(argThat((Object e) -> e instanceof AmlHoldDecided d && !d.released()));
        AmlCase c = cases.get(alert.getCaseId());
        assertThat(blocked.caseNo()).isEqualTo(c.getCaseNo());

        assertThatThrownBy(() -> service.proposeClosure(c.getId(), new AmlDtos.ClosureRequest(CaseOutcome.STR_FILED, "Filed"), officer))
                .hasMessageContaining("FIU's reference");
        AmlDtos.StrSummary str = service.generateStr(c.getId(), new AmlDtos.StrRequest("Funds in and out within hours, unexplained", "Payment blocked"), officer);
        String xml = service.strXml(str.id(), officer);
        assertThat(xml).contains("<report_code>STR</report_code>", "<t_from_my_client>", "<first_name>Asha</first_name>",
                "<amount_local>3000000.00</amount_local>", "<indicator>SANCTIONS_POTENTIAL</indicator>");
        verify(auditWriter).write(argThat(e -> e.action().equals("VIEW") && e.entityType().equals("StrReport")));
        assertThatThrownBy(() -> service.submitted(str.id(), new AmlDtos.SubmittedRequest("FIU-2026-118"), officer))
                .hasMessage("You cannot approve a change you made");
        service.submitted(str.id(), new AmlDtos.SubmittedRequest("FIU-2026-118"), mlro);

        service.proposeClosure(c.getId(), new AmlDtos.ClosureRequest(CaseOutcome.STR_FILED, "STR filed; relationship under review"), officer);
        assertThatThrownBy(() -> service.approveClosure(c.getId(), officer)).hasMessage("You cannot approve a change you made");
        AmlDtos.CaseView closed = service.approveClosure(c.getId(), mlro);
        assertThat(closed.amlCase().getStatus()).isEqualTo(CaseStatus.CLOSED);
        verify(riskDirectory).raiseRisk(eq(tenantId), eq(customerId), contains("STR_FILED"));
    }

    @Test
    void ruleChangesNeedASecondPersonAndBumpTheVersion() {
        AmlSettings s = new AmlSettings();
        s.setTenantId(tenantId);
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.of(s));
        AmlDtos.Settings change = new AmlDtos.Settings(new BigDecimal("5000000"), 80, 3, 10, new BigDecimal("1000000"), 180, new BigDecimal("500000"),
                30, 60, 90, 120, "TZ-FIU-0042");
        assertThatThrownBy(() -> service.proposeSettings(new AmlDtos.Settings(change.cashThreshold(), 80, 3, 10, change.rapidMinimum(), 180,
                change.dormantMinimum(), 70, 60, 90, 120, null), officer)).hasMessageContaining("Scores must rise");
        service.proposeSettings(change, officer);
        assertThat(s.getCashThreshold()).as("not yet").isEqualByComparingTo("10000000");
        assertThatThrownBy(() -> service.approveSettings(officer)).hasMessage("You cannot approve a change you made");
        AmlDtos.SettingsView v = service.approveSettings(mlro);
        assertThat(v.ruleVersion()).isEqualTo(2);
        assertThat(v.current().cashThreshold()).isEqualByComparingTo("5000000");
        assertThat(v.pending()).isNull();
    }

    private TransactionMonitor.Check withdrawal(String key, String amount) {
        return new TransactionMonitor.Check(tenantId, customerId, "SAVINGS_WITHDRAWAL:" + key, "SAVINGS_WITHDRAWAL", true, "BANK", new BigDecimal(amount), "TZS",
                "SA-1", null, LocalDate.now().minusDays(3), Set.of(), officer.userId());
    }

    @SuppressWarnings("unchecked")
    private static <T extends BaseEntity<UUID>> void store(JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = (T) inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
            map.put(e.getId(), e);
            return e;
        });
    }
}
