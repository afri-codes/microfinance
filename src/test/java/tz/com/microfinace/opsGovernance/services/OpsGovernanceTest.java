package tz.com.microfinace.opsGovernance.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.*;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OpsGovernanceTest {
    private final AuthContext ops = new AuthContext(UUID.randomUUID(), null, null, "PLATFORM");
    private final UUID tz1 = UUID.randomUUID(), tz2 = UUID.randomUUID(), tz3 = UUID.randomUUID();
    private final AuthContext institution = new AuthContext(UUID.randomUUID(), tz1, null, "ADMIN");

    private final IncidentRepository incidentRepository = mock(IncidentRepository.class);
    private final IncidentEventRepository eventRepository = mock(IncidentEventRepository.class);
    private final IncidentTaskRepository taskRepository = mock(IncidentTaskRepository.class);
    private final RegulatoryReportRepository reportRepository = mock(RegulatoryReportRepository.class);
    private final ResilienceTestRepository resilienceRepository = mock(ResilienceTestRepository.class);
    private final TenantService tenantService = mock(TenantService.class);
    private final IntegrityCheck integrityCheck = mock(IntegrityCheck.class);
    private final Map<UUID, Incident> incidents = new LinkedHashMap<>();
    private final Map<UUID, IncidentEvent> events = new LinkedHashMap<>();
    private final Map<UUID, IncidentTask> tasks = new LinkedHashMap<>();
    private final Map<UUID, RegulatoryReport> reports = new LinkedHashMap<>();
    private IncidentService incidentService;

    @BeforeEach
    void setUp() {
        store(incidentRepository, incidents);
        store(eventRepository, events);
        store(taskRepository, tasks);
        store(reportRepository, reports);
        when(incidentRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(incidents.get(inv.getArgument(0))));
        when(taskRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(tasks.get(inv.getArgument(0))));
        when(eventRepository.findByIncidentIdOrderByAt(any())).thenAnswer(inv -> events.values().stream().filter(e -> e.getIncidentId().equals(inv.getArgument(0))).toList());
        when(taskRepository.findByIncidentIdOrderByCreatedAt(any())).thenAnswer(inv -> tasks.values().stream().filter(t -> t.getIncidentId().equals(inv.getArgument(0))).toList());
        when(reportRepository.findByIncidentIdOrderByTenantIdAscStageAsc(any())).thenAnswer(inv -> reports.values().stream()
                .filter(r -> r.getIncidentId().equals(inv.getArgument(0))).toList());
        when(reportRepository.existsByIncidentIdAndTenantIdAndStage(any(), any(), any())).thenAnswer(inv -> reports.values().stream().anyMatch(r ->
                r.getIncidentId().equals(inv.getArgument(0)) && r.getTenantId().equals(inv.getArgument(1)) && r.getStage() == inv.getArgument(2)));
        when(reportRepository.findByIdAndTenantId(any(), any())).thenAnswer(inv -> Optional.ofNullable(reports.get(inv.getArgument(0)))
                .filter(r -> r.getTenantId().equals(inv.getArgument(1))));
        when(tenantService.getTenant(any())).thenAnswer(inv -> {
            TenantResponse t = new TenantResponse();
            t.setId(inv.getArgument(0));
            t.setLegalName("SACCO " + inv.getArgument(0).toString().substring(0, 4));
            t.setCountryCode("TZ");
            t.setRegulator("Bank of Tanzania");
            return t;
        });
        incidentService = new IncidentService(incidentRepository, eventRepository, taskRepository, reportRepository, tenantService, integrityCheck);
    }

    @Test
    void classificationFollowsTheCriteria() {
        Incident i = incident(PlatformComponent.REPORTING, 30);
        assertThat(IncidentClassifier.classify(i, LocalDateTime.now()).severity()).isEqualTo(4);
        i.setComponent(PlatformComponent.PAYMENTS);
        assertThat(IncidentClassifier.classify(i, LocalDateTime.now())).satisfies(c -> {
            assertThat(c.severity()).isEqualTo(3);
            assertThat(c.major()).isFalse();
        });
        i.setStartedAt(LocalDateTime.now().minusMinutes(90)); // beyond the tier 1 RTO of 60
        assertThat(IncidentClassifier.classify(i, LocalDateTime.now())).satisfies(c -> {
            assertThat(c.major()).isTrue();
            assertThat(c.severity()).isEqualTo(2);
            assertThat(c.criteria()).anyMatch(s -> s.contains("beyond the TIER_1 recovery time of 60"));
        });
        i.setDataLost(true);
        assertThat(IncidentClassifier.classify(i, LocalDateTime.now()).severity()).isEqualTo(1);
    }

    @Test
    void reportDeadlinesFollowTheRegulator() {
        LocalDateTime detected = LocalDateTime.of(2026, 11, 14, 8, 0), classified = detected.plusHours(2);
        assertThat(RegulatorTemplate.forCountry("TZ")).isEqualTo(RegulatorTemplate.BOT_TZ);
        assertThat(RegulatorTemplate.BOT_TZ.deadline(RegulatoryReport.Stage.INITIAL, detected, classified, null)).isEqualTo(classified.plusHours(24));
        assertThat(RegulatorTemplate.forCountry("DE")).isEqualTo(RegulatorTemplate.DORA_EU);
        assertThat(RegulatorTemplate.DORA_EU.deadline(RegulatoryReport.Stage.INITIAL, detected, detected.plusHours(23), null))
                .as("4 hours after classification but no later than 24 after detection").isEqualTo(detected.plusHours(24));
        assertThat(RegulatorTemplate.BOT_TZ.deadline(RegulatoryReport.Stage.FINAL, detected, classified, detected.plusDays(1))).isEqualTo(detected.plusDays(31));
        assertThat(IncidentService.workingDaysAfter(LocalDate.of(2026, 11, 13), 10)).as("Friday + 10 working days").isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void aMajorIncidentIsDeclaredReportedReviewedAndClosedOnlyWhenEverythingIsDone() {
        IncidentService.IncidentView v = incidentService.detect(new IncidentService.DetectRequest("Mobile money callbacks failing", "Provider returns 503",
                IncidentCategory.PAYMENT, PlatformComponent.PAYMENTS, LocalDateTime.now().minusMinutes(20), "Mobile money payments are delayed"), ops);
        UUID id = v.incident().getId();
        assertThat(v.tasks()).hasSize(5).allMatch(t -> t.getKind() == IncidentTask.Kind.RECOVERY);
        assertThat(v.incident().isMajor()).isFalse();
        assertThatThrownBy(() -> incidentService.detect(new IncidentService.DetectRequest("x", null, IncidentCategory.PAYMENT, PlatformComponent.PAYMENTS, null, null),
                institution)).hasMessageContaining("managed by the platform");

        v = incidentService.classify(id, new IncidentService.ClassifyRequest(Set.of(tz1, tz2, tz3), 4200, false, new BigDecimal("35000000"), "MEDIUM"), ops);
        assertThat(v.incident().isMajor()).isTrue();
        assertThat(v.incident().getSeverity()).isEqualTo(2);
        assertThat(v.timeline()).anyMatch(e -> e.getKind().equals("MAJOR_DECLARED"));
        assertThat(v.reports()).hasSize(3).allSatisfy(r -> {
            assertThat(r.getStage()).isEqualTo(RegulatoryReport.Stage.INITIAL);
            assertThat(r.getTemplate()).isEqualTo("BOT_TZ");
            assertThat(r.getContent()).contains("Bank of Tanzania ICT incident report - INITIAL REPORT", "customers 4200", "money at risk 35000000");
        });

        // the institution sees a notice and records its submission
        RegulatoryReport mine = v.reports().stream().filter(r -> r.getTenantId().equals(tz1)).findFirst().orElseThrow();
        assertThat(incidentService.submitted(mine.getId(), "BOT/ICT/2026/77", institution).getRegulatorReference()).isEqualTo("BOT/ICT/2026/77");

        when(integrityCheck.run(false)).thenReturn(new IntegrityCheck.Result(LocalDateTime.now(), true, null,
                List.of(new IntegrityCheck.TenantResult(tz1, "A", true, true, null, List.of()))));
        v = incidentService.verifyIntegrity(id, ops);
        assertThat(v.tasks()).filteredOn(t -> t.getDoneAt() != null).hasSize(2);
        incidentService.update(id, new IncidentService.UpdateRequest("Provider fixed its gateway", null, IncidentStatus.RESOLVED), ops);
        assertThatThrownBy(() -> incidentService.close(id, ops)).hasMessageContaining("post-incident review");
        incidentService.review(id, new IncidentService.ReviewRequest("Provider certificate expired", List.of(
                new IncidentService.Action("Monitor provider certificate expiry", ops.userId(), LocalDate.now().plusDays(14)))), ops);
        assertThatThrownBy(() -> incidentService.close(id, ops)).hasMessageContaining("Still open: Contain the cause");
        for (IncidentTask t : List.copyOf(tasks.values())) {
            if (t.getDoneAt() == null) incidentService.taskDone(id, t.getId(), new IncidentService.TaskDone("done"), ops);
        }
        v = incidentService.close(id, ops);
        assertThat(v.incident().getStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(v.reports()).filteredOn(r -> r.getStage() == RegulatoryReport.Stage.FINAL).hasSize(3)
                .allSatisfy(r -> assertThat(r.getContent()).contains("Root cause: Provider certificate expired", "Monitor provider certificate expiry"));
    }

    @Test
    void aFailedIntegrityCheckRaisesOneIncidentAndABrokenChainIsMajor() {
        when(incidentRepository.findFirstByAutomaticTrueAndTitleAndStatusNot(any(), any())).thenAnswer(inv -> incidents.values().stream()
                .filter(i -> i.isAutomatic() && i.getTitle().equals(inv.getArgument(0)) && i.getStatus() != IncidentStatus.CLOSED).findFirst());
        IntegrityCheck.Result failed = new IntegrityCheck.Result(LocalDateTime.now(), true, null,
                List.of(new IntegrityCheck.TenantResult(tz1, "Ziwa SACCOS", true, false, "the record's content does not match its hash", List.of())));
        incidentService.on(new IntegrityCheck.IntegrityFailed(failed));
        incidentService.on(new IntegrityCheck.IntegrityFailed(failed));

        assertThat(incidents.values()).singleElement().satisfies(i -> {
            assertThat(i.getTitle()).isEqualTo("Audit trail chain broken");
            assertThat(i.getCategory()).isEqualTo(IncidentCategory.SECURITY);
            assertThat(i.isAutomatic()).isTrue();
            assertThat(i.isMajor()).isTrue();
            assertThat(i.getAffectedTenants()).containsExactly(tz1);
            assertThat(i.getDescription()).contains("Ziwa SACCOS: audit chain: the record's content does not match its hash");
        });
    }

    @Test
    void resilienceResultsAreJudgedAgainstTheTierTargets() {
        when(resilienceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        ResilienceService service = new ResilienceService(resilienceRepository, integrityCheck);
        ResilienceTest backup = service.record(new ResilienceService.TestRequest(ResilienceTest.Type.BACKUP_RESTORE, PlatformComponent.LEDGER, tz1, null,
                null, 45, true, null, null, null), ops);
        assertThat(backup.isPassed()).isTrue();
        assertThat(service.record(new ResilienceService.TestRequest(ResilienceTest.Type.BACKUP_RESTORE, PlatformComponent.LEDGER, tz1, null, null, 75, true,
                null, null, null), ops).getResultReason()).contains("beyond the TIER_1 RTO of 60");

        when(integrityCheck.run(false)).thenReturn(new IntegrityCheck.Result(LocalDateTime.now(), true, null,
                List.of(new IntegrityCheck.TenantResult(tz1, "Ziwa", false, true, null, List.of("loan portfolio 1210: subledger 10.00, ledger 20.00")))));
        ResilienceTest failover = service.record(new ResilienceService.TestRequest(ResilienceTest.Type.REGIONAL_FAILOVER, PlatformComponent.PAYMENTS, null, null,
                2, 40, null, null, null, null), ops);
        assertThat(failover.isPassed()).isFalse();
        assertThat(failover.getIntegrityOk()).isFalse();
        assertThat(failover.getResultReason()).contains("integrity check after the test failed", "ledger does not balance");
        assertThat(service.record(new ResilienceService.TestRequest(ResilienceTest.Type.PENETRATION_TEST, PlatformComponent.IDENTITY, null, null, null, null,
                null, 1, null, null), ops).getResultReason()).contains("1 critical finding(s) still open");
    }

    @Test
    void releasesNeedTheirGatesOrAWaiver() {
        ReleaseRepository repo = mock(ReleaseRepository.class);
        Map<String, Release> byVersion = new HashMap<>();
        when(repo.save(any())).thenAnswer(inv -> { Release r = inv.getArgument(0); byVersion.put(r.getVersion(), r); return r; });
        when(repo.findByVersion(any())).thenAnswer(inv -> Optional.ofNullable(byVersion.get(inv.getArgument(0))));
        ReleaseService service = new ReleaseService(repo);

        service.register(release("1.4.0", List.of("asha"), false, null, true, 0), ops);
        assertThatThrownBy(() -> service.approve("1.4.0", null, ops)).hasMessageContaining("no peer review by someone other than the author");
        service.register(release("1.4.1", List.of("baraka"), true, null, true, 2), ops);
        assertThatThrownBy(() -> service.approve("1.4.1", null, ops)).hasMessageContaining("senior reviewer").hasMessageContaining("2 critical dependency");
        ReleaseService.ReleaseView waived = service.approve("1.4.1", "Fix not available upstream; not reachable from the internet; CVE review CR-88", ops);
        assertThat(waived.release().getStatus()).isEqualTo(Release.Status.APPROVED);
        assertThat(waived.release().getWaiver()).contains("CR-88", "waived:");
        service.register(release("1.4.2", List.of("baraka"), false, null, false, 0), ops);
        assertThatThrownBy(() -> service.approve("1.4.2", "please", ops)).hasMessageContaining("image is not signed");
        assertThatThrownBy(() -> service.deployed("1.4.2", ops)).hasMessageContaining("Only an approved release");
        assertThat(service.deployed("1.4.1", ops).release().getStatus()).isEqualTo(Release.Status.DEPLOYED);
    }

    @Test
    void failedEvidenceOpensATaskThatPassingEvidenceCloses() {
        ControlRepository controls = mock(ControlRepository.class);
        EvidenceRepository evidence = mock(EvidenceRepository.class);
        ControlTaskRepository controlTasks = mock(ControlTaskRepository.class);
        Control c = new Control();
        c.setId(UUID.randomUUID());
        c.setCode("HR-01");
        c.setTitle("Training");
        c.setFrameworks("ISO27001:A.6.3; SOC2:CC1.4");
        c.setFrequencyDays(366);
        c.setFixSlaDays(30);
        List<ControlTask> taskList = new ArrayList<>();
        when(controls.findByCode("HR-01")).thenReturn(Optional.of(c));
        when(controls.findAllByOrderByCode()).thenReturn(List.of(c));
        when(evidence.save(any())).thenAnswer(inv -> { Evidence e = inv.getArgument(0); e.setId(UUID.randomUUID()); return e; });
        when(controlTasks.save(any())).thenAnswer(inv -> { ControlTask t = inv.getArgument(0); if (!taskList.contains(t)) taskList.add(t); return t; });
        when(controlTasks.findByControlIdAndClosedAtIsNull(c.getId())).thenAnswer(inv -> taskList.stream().filter(t -> t.getClosedAt() == null).toList());
        ControlService service = new ControlService(controls, evidence, controlTasks, resilienceRepository, incidentRepository, mock(ReleaseRepository.class),
                integrityCheck, mock(tz.com.microfinace.keySecrets.services.VaultClient.class), mock(org.springframework.transaction.PlatformTransactionManager.class));

        service.addEvidence("HR-01", new ControlService.ManualEvidence(false, "62% of staff trained", null, Evidence.Source.MANUAL), ops);
        assertThat(c.getStatus()).isEqualTo(Control.Status.FAILING);
        assertThat(taskList).singleElement().satisfies(t -> {
            assertThat(t.getDueOn()).isEqualTo(LocalDate.now().plusDays(30));
            assertThat(t.getProblem()).isEqualTo("62% of staff trained");
        });
        service.addEvidence("HR-01", new ControlService.ManualEvidence(false, "still 70%", null, Evidence.Source.MANUAL), ops);
        assertThat(taskList).as("one open task per control").hasSize(1);
        service.addEvidence("HR-01", new ControlService.ManualEvidence(true, "100% trained (LMS export)", UUID.randomUUID(), Evidence.Source.INTERNAL_AUDIT), ops);
        assertThat(c.getStatus()).isEqualTo(Control.Status.PASSING);
        assertThat(taskList.get(0).getClosedAt()).isNotNull();
        assertThat(service.frameworks()).extracting(ControlService.FrameworkSummary::framework).containsExactly("ISO27001", "SOC2");
    }

    @Test
    void uptimeCountsOverlappingTier1OutagesOnce() {
        Incident a = incident(PlatformComponent.LEDGER, 0), b = incident(PlatformComponent.PAYMENTS, 0), report = incident(PlatformComponent.REPORTING, 0);
        LocalDateTime start = java.time.YearMonth.now().minusMonths(1).atDay(10).atTime(10, 0);
        a.setStartedAt(start);
        a.setResolvedAt(start.plusMinutes(60));
        b.setStartedAt(start.plusMinutes(30));
        b.setResolvedAt(start.plusMinutes(90));
        report.setStartedAt(start);
        report.setResolvedAt(start.plusDays(1));
        when(incidentRepository.findByCategoryAndStartedAtAfter(eq(IncidentCategory.AVAILABILITY), any())).thenReturn(List.of(a, b, report));
        TrustService trust = new TrustService(mock(TrustDocumentRepository.class), incidentRepository, mock(ControlService.class),
                mock(tz.com.microfinace.DocumentManagement.services.FileService.class));
        TrustService.Uptime last = trust.uptime(2).get(0);
        assertThat(last.downtimeMinutes()).as("10:00-11:30, tier 3 reporting left out").isEqualTo(90);
        assertThat(last.uptimePercent()).isLessThan(new BigDecimal("100")).isGreaterThan(new BigDecimal("99.7"));
    }

    private static Incident incident(PlatformComponent component, int minutesAgo) {
        Incident i = new Incident();
        i.setTitle("t");
        i.setCategory(IncidentCategory.AVAILABILITY);
        i.setComponent(component);
        i.setStartedAt(LocalDateTime.now().minusMinutes(minutesAgo));
        i.setDetectedAt(LocalDateTime.now());
        return i;
    }

    private static ReleaseService.ReleaseRequest release(String version, List<String> reviewers, boolean sensitive, String senior, boolean signed, int depCritical) {
        return new ReleaseService.ReleaseRequest(version, "abc123", "sha256:feed", signed, "beef", "asha", reviewers, sensitive, senior, true, true, true, 0,
                depCritical, 0, true, "Faster statements", null);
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
