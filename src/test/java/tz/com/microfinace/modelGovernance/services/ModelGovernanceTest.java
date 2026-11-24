package tz.com.microfinace.modelGovernance.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.modelGovernance.entities.*;
import tz.com.microfinace.modelGovernance.repositories.*;
import tz.com.microfinace.riskScoring.entities.Scorecard;
import tz.com.microfinace.riskScoring.repositories.ScorecardRepository;
import tz.com.microfinace.riskScoring.services.ScorecardGovernance;
import tz.com.microfinace.riskScoring.services.ScoringModel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ModelGovernanceTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext owner = ctx(), validator = ctx(), committee = ctx(), ops = ctx();
    private final Map<UUID, GovernedModel> models = new LinkedHashMap<>();
    private final Map<UUID, ModelVersion> versions = new LinkedHashMap<>();
    private final Map<UUID, ValidationReport> reports = new HashMap<>();
    private final Map<UUID, ModelMetric> metrics = new LinkedHashMap<>();
    private final Map<UUID, ModelTask> tasks = new LinkedHashMap<>();
    private final Map<Integer, Scorecard> cards = new TreeMap<>();
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ScorecardBacktest backtest = mock(ScorecardBacktest.class);
    /** When true, recent applicants are all thin files: the population has shifted. */
    private boolean shifted;
    private ModelGovernanceService service;

    @BeforeEach
    void setUp() {
        GovernedModelRepository mr = mock(GovernedModelRepository.class);
        when(mr.save(any())).thenAnswer(inv -> put(models, inv.getArgument(0)));
        when(mr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(models.get(inv.getArgument(0))));
        when(mr.findByIdAndTenantId(any(), argThat(t -> !tenantId.equals(t)))).thenReturn(Optional.empty());
        when(mr.existsByTenantIdAndCode(eq(tenantId), any())).thenAnswer(inv -> models.values().stream().anyMatch(m -> m.getCode().equals(inv.getArgument(1))));
        when(mr.findFirstByTenantIdAndTypeAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> models.values().stream()
                .filter(m -> m.getType() == inv.getArgument(1) && m.getStatus() == inv.getArgument(2)).findFirst());
        when(mr.findFirstByTenantIdAndTypeOrderByCreatedAtDesc(eq(tenantId), any())).thenAnswer(inv -> models.values().stream()
                .filter(m -> m.getType() == inv.getArgument(1)).reduce((a, b) -> b));
        when(mr.findByTenantIdOrderByCode(tenantId)).thenAnswer(inv -> new ArrayList<>(models.values()));

        ModelVersionRepository vr = mock(ModelVersionRepository.class);
        when(vr.save(any())).thenAnswer(inv -> put(versions, inv.getArgument(0)));
        when(vr.findByModelIdAndVersion(any(), anyInt())).thenAnswer(inv -> of(inv.getArgument(0)).stream().filter(v -> v.getVersion() == (int) inv.getArgument(1)).findFirst());
        when(vr.findByModelIdOrderByVersionDesc(any())).thenAnswer(inv -> of(inv.getArgument(0)).stream()
                .sorted(Comparator.comparingInt(ModelVersion::getVersion).reversed()).toList());
        when(vr.findFirstByModelIdOrderByVersionDesc(any())).thenAnswer(inv -> of(inv.getArgument(0)).stream().max(Comparator.comparingInt(ModelVersion::getVersion)));
        when(vr.findFirstByModelIdAndStatus(any(), any())).thenAnswer(inv -> of(inv.getArgument(0)).stream().filter(v -> v.getStatus() == inv.getArgument(1)).findFirst());
        when(vr.findByModelIdAndStatusIn(any(), any())).thenAnswer(inv -> of(inv.getArgument(0)).stream()
                .filter(v -> ((Collection<?>) inv.getArgument(1)).contains(v.getStatus())).toList());
        when(vr.findFirstByModelIdAndStatusOrderByDeployedAtDesc(any(), any())).thenAnswer(inv -> of(inv.getArgument(0)).stream()
                .filter(v -> v.getStatus() == inv.getArgument(1)).max(Comparator.comparing(ModelVersion::getDeployedAt)));

        ValidationReportRepository rr = mock(ValidationReportRepository.class);
        when(rr.save(any())).thenAnswer(inv -> put(reports, inv.getArgument(0)));
        when(rr.findById(any())).thenAnswer(inv -> Optional.ofNullable(reports.get(inv.getArgument(0))));

        ModelMetricRepository xr = mock(ModelMetricRepository.class);
        when(xr.save(any())).thenAnswer(inv -> put(metrics, inv.getArgument(0)));
        when(xr.findByVersionIdAndMetricDate(any(), any())).thenAnswer(inv -> metrics.values().stream()
                .filter(x -> x.getVersionId().equals(inv.getArgument(0)) && x.getMetricDate().equals(inv.getArgument(1))).findFirst());
        when(xr.findByModelIdAndMetricDateBetweenOrderByMetricDateDesc(any(), any(), any())).thenAnswer(inv -> metrics.values().stream()
                .filter(x -> x.getModelId().equals(inv.getArgument(0))).sorted(Comparator.comparing(ModelMetric::getMetricDate).reversed()).toList());

        ModelTaskRepository tr = mock(ModelTaskRepository.class);
        when(tr.save(any())).thenAnswer(inv -> put(tasks, inv.getArgument(0)));
        when(tr.findByTenantIdAndClosedAtIsNullOrderByDueOn(tenantId)).thenAnswer(inv -> tasks.values().stream().filter(t -> t.getClosedAt() == null).toList());
        when(tr.existsByModelIdAndVersionIdAndClosedAtIsNull(any(), any())).thenAnswer(inv -> tasks.values().stream().anyMatch(t -> t.getClosedAt() == null
                && t.getModelId().equals(inv.getArgument(0)) && Objects.equals(t.getVersionId(), inv.getArgument(1))));

        ScorecardRepository sr = mock(ScorecardRepository.class);
        when(sr.save(any())).thenAnswer(inv -> {
            Scorecard s = inv.getArgument(0);
            cards.put(s.getVersion(), s);
            return s;
        });
        when(sr.findByTenantIdAndVersion(eq(tenantId), anyInt())).thenAnswer(inv -> Optional.ofNullable(cards.get((Integer) inv.getArgument(1))));
        when(sr.findByTenantIdOrderByVersionDesc(tenantId)).thenAnswer(inv -> new ArrayList<>(cards.values()));

        when(backtest.sample(eq(tenantId), any(), any(), any())).thenAnswer(inv -> population(inv.getArgument(1), inv.getArgument(2), inv.getArgument(3)));
        service = new ModelGovernanceService(mr, vr, rr, xr, tr, sr, backtest, events);
    }

    @Test
    void theMathsBehindTheJudgement() {
        assertThat(ModelMath.auc(List.of(700, 650, 600, 400, 350), List.of(false, false, false, true, true))).isEqualByComparingTo("1.0000");
        assertThat(ModelMath.auc(List.of(500, 500, 500, 500), List.of(false, true, false, true))).isEqualByComparingTo("0.5000"); // ties count half
        assertThat(ModelMath.auc(List.of(500, 600), List.of(false, false))).isNull();
        assertThat(ModelMath.gini(new BigDecimal("0.7500"))).isEqualByComparingTo("0.5000");
        Map<String, BigDecimal> base = ModelMath.shares(ModelMath.bandCounts(List.of("A", "B", "B", "C", "C", "C", "D", "D", "E", "E")));
        assertThat(ModelMath.psi(base, ModelMath.bandCounts(List.of("A", "B", "B", "C", "C", "C", "D", "D", "E", "E")))).isEqualByComparingTo("0");
        assertThat(ModelMath.psi(base, ModelMath.bandCounts(Collections.nCopies(10, "E")))).isGreaterThan(new BigDecimal("0.25"));

        List<Map<String, String>> who = new ArrayList<>();
        List<Boolean> ok = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            who.add(Map.of("gender", i % 2 == 0 ? "FEMALE" : "MALE"));
            ok.add(i % 2 == 0 ? i % 4 == 0 : true); // women 50%, men 100%
        }
        ModelMath.Fairness f = ModelMath.fairness(who, ok, 10);
        assertThat(f.minRatio()).isEqualByComparingTo("0.5000");
        assertThat(f.worst()).startsWith("gender: FEMALE 0.5000 against MALE 1.0000");
    }

    @Test
    void registerValidateApproveDeployAndRollBackWithThreeDifferentPeople() {
        draftScorecard(2, ScoringModel.defaults().basePoints() + 5, "LOAN_CYCLE");
        ModelGovernanceService.ModelView m = register(GovernedModel.RiskTier.HIGH);
        UUID id = m.model().getId();
        assertThat(service.select(tenantId)).as("registered but no champion yet: scoring unchanged").isEmpty();
        assertThat(service.registered(tenantId)).isTrue();

        service.addVersion(id, new ModelGovernanceService.VersionRequest(0, null, "The built-in scorecard in use since go-live", "Expert-set points"), owner);
        assertThatThrownBy(() -> service.validate(id, 1, validation(), owner)).hasMessageContaining("independent");
        ModelGovernanceService.VersionView v1 = service.validate(id, 1, validation(), validator);
        assertThat(v1.version().getStatus()).isEqualTo(ModelVersion.Status.VALIDATED);
        assertThat(v1.validation().getGini()).isGreaterThan(new BigDecimal("0.20"));
        assertThat(v1.validation().getSampleSize()).isEqualTo(300);
        assertThat(v1.validation().getFairnessMinRatio()).isNotNull();
        assertThat(v1.version().getBaseline()).contains("\"A\"");

        assertThatThrownBy(() -> service.decide(id, 1, approve(null), validator)).hasMessageContaining("someone other than");
        assertThatThrownBy(() -> service.decide(id, 1, approve(null), committee)).hasMessageContaining("minute");
        service.decide(id, 1, approve("MRC 3/2026 item 4"), committee);
        verify(events).publishEvent(any(ModelGovernanceService.ModelApproved.class));
        service.deploy(id, 1, deploy(ModelGovernanceService.Mode.CHAMPION), ops); // the first champion replaces ungoverned scoring
        assertThat(service.select(tenantId)).hasValueSatisfying(s -> assertThat(s.champion()).isZero());

        service.addVersion(id, new ModelGovernanceService.VersionRequest(2, null, "Recalibrated on 2026 outcomes", "Assessments and loans 2024-26"), owner);
        assertThatThrownBy(() -> service.deploy(id, 2, deploy(ModelGovernanceService.Mode.SHADOW), ops)).hasMessageContaining("Only an approved version");
        service.validate(id, 2, validation(), validator);
        service.decide(id, 2, approve("MRC 4/2026 item 2"), committee);
        assertThatThrownBy(() -> service.deploy(id, 2, deploy(ModelGovernanceService.Mode.CHAMPION), ops)).hasMessageContaining("in shadow or as challenger for 14 days");
        service.deploy(id, 2, deploy(ModelGovernanceService.Mode.SHADOW), ops);
        assertThat(service.select(tenantId)).hasValueSatisfying(s -> {
            assertThat(s.champion()).isZero();
            assertThat(s.shadows()).containsExactly(2);
        });
        version(id, 2).setShadowSince(LocalDateTime.now().minusDays(15));
        service.deploy(id, 2, deploy(ModelGovernanceService.Mode.CHAMPION), ops);
        assertThat(version(id, 1).getStatus()).isEqualTo(ModelVersion.Status.SUPERSEDED);
        assertThat(cards.get(2).getStatus()).as("the scorecard's own status follows").isEqualTo(Scorecard.Status.APPROVED);

        service.rollback(id, "Complaints about declines in Mwanza", ops);
        assertThat(version(id, 2).getStatus()).isEqualTo(ModelVersion.Status.ROLLED_BACK);
        assertThat(version(id, 1).getStatus()).isEqualTo(ModelVersion.Status.CHAMPION);
        assertThat(cards.get(2).getStatus()).isEqualTo(Scorecard.Status.RETIRED);
        assertThat(service.openTasks(owner)).singleElement().satisfies(t -> {
            assertThat(t.getOwnerId()).isEqualTo(owner.userId());
            assertThat(t.getProblem()).contains("rolled back to version 1");
        });
        service.rollback(id, "Built-in scorecard also suspect", ops);
        ScorecardGovernance.Selection s = service.select(tenantId).orElseThrow();
        assertThat(s.champion()).as("nothing approved to return to: rule-based").isNull();
        assertThat(service.get(id, owner).scoring()).contains("rule-based");
        draftScorecard(3, ScoringModel.defaults().basePoints(), "LOAN_CYCLE");
        service.addVersion(id, new ModelGovernanceService.VersionRequest(3, null, "Fix after the rollback", "2024-26"), owner);
        service.validate(id, 3, validation(), validator);
        service.decide(id, 3, approve("MRC 5/2026 item 1"), committee);
        service.deploy(id, 3, deploy(ModelGovernanceService.Mode.CHAMPION), ops); // no champion to shadow against
        assertThat(service.select(tenantId)).hasValueSatisfying(x -> assertThat(x.champion()).isEqualTo(3));
        verify(events, times(2)).publishEvent(any(ModelGovernanceService.ModelRolledBack.class));

        assertThatThrownBy(() -> service.setThresholds(id, new ModelGovernanceService.Thresholds(null, new BigDecimal("0.9"), null, null, null, null, null,
                "fewer alerts"), owner)).hasMessageContaining("owner cannot");
        service.retireModel(id, "Replaced by the 2027 model", ops);
        assertThat(service.select(tenantId)).hasValueSatisfying(x -> assertThat(x.champion()).isNull());
        assertThat(versions.values()).allSatisfy(v -> assertThat(v.getStatus()).isIn(ModelVersion.Status.RETIRED));
    }

    @Test
    void aProtectedAttributeFailsValidationAndAFailedVersionCannotBeApproved() {
        draftScorecard(2, ScoringModel.defaults().basePoints(), "AGE_YEARS");
        UUID id = register(GovernedModel.RiskTier.MEDIUM).model().getId();
        service.addVersion(id, new ModelGovernanceService.VersionRequest(2, null, "Adds age", "2025 applications"), owner);
        ModelGovernanceService.VersionView v = service.validate(id, 1, new ModelGovernanceService.ValidationRequest(ValidationReport.Outcome.PASS, "Strong",
                "Reasons clear", List.of(), null), validator);
        assertThat(v.version().getStatus()).as("a HIGH finding fails it, whatever the validator recommends").isEqualTo(ModelVersion.Status.VALIDATION_FAILED);
        assertThat(v.validation().getFindings()).contains("AGE_YEARS is a protected attribute");
        assertThatThrownBy(() -> service.decide(id, 1, approve(null), committee)).hasMessageContaining("failed validation cannot be approved");
        service.decide(id, 1, new ModelGovernanceService.DecisionRequest(ModelVersion.Decision.REJECT, null, null, "Uses age"), committee);
        assertThat(cards.get(2).getStatus()).isEqualTo(Scorecard.Status.REJECTED);
    }

    @Test
    void driftBreachingTheThresholdRollsTheChampionBackAutomatically() {
        draftScorecard(2, ScoringModel.defaults().basePoints() + 5, "LOAN_CYCLE");
        UUID id = register(GovernedModel.RiskTier.MEDIUM).model().getId();
        for (int sv : List.of(0, 2)) {
            int v = service.addVersion(id, new ModelGovernanceService.VersionRequest(sv, null, "v", "2024-26"), owner).version().getVersion();
            service.validate(id, v, validation(), validator);
            service.decide(id, v, approve(null), committee);
            service.deploy(id, v, deploy(ModelGovernanceService.Mode.CHAMPION), ops);
        }
        List<ModelMetric> calm = service.monitor(tenantId, id, LocalDate.now(), true, null);
        assertThat(calm).singleElement().satisfies(x -> assertThat(x.getStatus()).isIn(ModelMetric.Status.OK, ModelMetric.Status.WARN));
        assertThat(version(id, 2).getStatus()).isEqualTo(ModelVersion.Status.CHAMPION);

        shifted = true;
        ModelMetric drift = service.monitor(tenantId, id, LocalDate.now(), false, null).get(0);
        assertThat(drift.getStatus()).isEqualTo(ModelMetric.Status.BREACH);
        assertThat(drift.getBreaches()).startsWith("PSI");
        verify(events).publishEvent(any(ModelGovernanceService.ModelDriftDetected.class));
        verify(events).publishEvent((Object) argThat((Object e) -> e instanceof ModelGovernanceService.ModelRolledBack r && r.automatic() && r.toVersion() == 1));
        assertThat(version(id, 2).getStatus()).isEqualTo(ModelVersion.Status.ROLLED_BACK);
        assertThat(version(id, 1).getStatus()).isEqualTo(ModelVersion.Status.CHAMPION);
        assertThat(service.openTasks(owner)).anySatisfy(t -> assertThat(t.getProblem()).contains("thresholds breached"));
        assertThatThrownBy(() -> service.deploy(id, 2, deploy(ModelGovernanceService.Mode.CHAMPION), ops)).hasMessageContaining("Only an approved version");
    }

    // ---------------------------------------------------------------- helpers

    /** 300 applicants over the last 300 days whose quality drives both their file and whether they defaulted. */
    private List<ScorecardBacktest.Row> population(ScoringModel.Config config, LocalDate from, LocalDate to) {
        List<ScorecardBacktest.Row> rows = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            LocalDateTime at = LocalDate.now().minusDays(i).atTime(10, 0);
            if (at.toLocalDate().isBefore(from) || at.toLocalDate().isAfter(to)) continue;
            int q = shifted && i < 30 ? 0 : i % 10;
            Map<String, BigDecimal> v = new HashMap<>();
            v.put("LOAN_CYCLE", BigDecimal.valueOf(q / 2 + 1));
            v.put("REPAID_LOANS", BigDecimal.valueOf(q / 2));
            v.put("WORST_DPD_HERE", q > 5 ? BigDecimal.ZERO : BigDecimal.TEN);
            v.put("SAVINGS_TO_LOAN_PCT", BigDecimal.valueOf(q * 4L));
            v.put("DEBT_SERVICE_PCT", BigDecimal.valueOf(50 - q * 4L));
            v.put("OTHER_LENDERS", BigDecimal.valueOf(q > 6 ? 0 : 2));
            v.put("BUREAU_ARREARS_DAYS", BigDecimal.ZERO);
            v.put("COLLATERAL_COVERAGE_PCT", BigDecimal.valueOf(q * 12L));
            v.put("GUARANTORS", BigDecimal.valueOf(q > 4 ? 2 : 1));
            v.put("KYC_RISK", BigDecimal.ZERO);
            ScoringModel.Score s = ScoringModel.score(config, v);
            Boolean bad = i < 60 ? null : q < 3 ^ i % 13 == 0; // the newest have no outcome yet; some noise
            Map<String, String> g = Map.of("gender", i % 3 == 0 ? "MALE" : "FEMALE", "age", i % 3 == 1 ? "18-25" : "26-35", "region", i % 7 == 0 ? "Mwanza" : "Dar");
            rows.add(new ScorecardBacktest.Row(UUID.randomUUID(), at, s.score(), s.band(), 0, s.score(), s.band(), bad, g, i % 2 == 0 ? "APPROVED" : null, false));
        }
        return rows;
    }

    private ModelGovernanceService.ModelView register(GovernedModel.RiskTier tier) {
        return service.register(new ModelGovernanceService.ModelCard("credit_scorecard", "Retail credit scorecard", GovernedModel.Type.CREDIT_SCORECARD,
                "Score individual loan applications", tier, "Own loan history, savings, credit bureau, KYC risk", "LOAN_CYCLE, REPAID_LOANS, DEBT_SERVICE_PCT, ...",
                "Individual borrowers in Tanzania, TZS loans up to 20M", owner.userId()), owner);
    }

    private void draftScorecard(int version, int basePoints, String extraCode) {
        ScoringModel.Config d = ScoringModel.defaults();
        List<ScoringModel.Characteristic> chars = new ArrayList<>(d.characteristics());
        if (!"LOAN_CYCLE".equals(extraCode)) {
            chars.add(new ScoringModel.Characteristic(extraCode, "SHORT_HISTORY", null, List.of(new ScoringModel.Bin(null, null, true, 0))));
        }
        Scorecard s = new Scorecard();
        s.setTenantId(tenantId);
        s.setVersion(version);
        s.setConfig(JSON.writeValueAsString(new ScoringModel.Config(basePoints, chars, d.cutoffs(), true, true, d.bShareOfMaxPercent(), d.nearCutoffPoints())));
        cards.put(version, s);
    }

    private static ModelGovernanceService.ValidationRequest validation() {
        return new ModelGovernanceService.ValidationRequest(null, "Ranks risk; bands monotone", "Every characteristic has a plain-language reason", List.of(), null);
    }

    private static ModelGovernanceService.DecisionRequest approve(String minute) {
        return new ModelGovernanceService.DecisionRequest(ModelVersion.Decision.APPROVE_WITH_CONDITIONS, "Monthly performance review for 6 months", minute, null);
    }

    private static ModelGovernanceService.DeployRequest deploy(ModelGovernanceService.Mode mode) {
        return new ModelGovernanceService.DeployRequest(mode, "Committee approval");
    }

    private ModelVersion version(UUID modelId, int v) {
        return of(modelId).stream().filter(x -> x.getVersion() == v).findFirst().orElseThrow();
    }

    private List<ModelVersion> of(UUID modelId) {
        return versions.values().stream().filter(v -> v.getModelId().equals(modelId)).toList();
    }

    private static <T extends tz.com.microfinace.common.BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        store.put(e.getId(), e);
        return e;
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }
}
