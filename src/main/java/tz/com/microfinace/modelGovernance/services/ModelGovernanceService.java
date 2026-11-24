package tz.com.microfinace.modelGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.modelGovernance.entities.*;
import tz.com.microfinace.modelGovernance.repositories.*;
import tz.com.microfinace.riskScoring.entities.Scorecard;
import tz.com.microfinace.riskScoring.repositories.ScorecardRepository;
import tz.com.microfinace.riskScoring.services.ScorecardGovernance;
import tz.com.microfinace.riskScoring.services.ScoringModel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Model lifecycle governance (BP-62, FR-CMP-06): register the card, add versions, validate independently, decide in
 * committee, deploy as shadow, challenger or champion, monitor (see {@link #monitor}), roll back and retire. The owner,
 * the validator and the committee member are three different people. For the credit scorecard this is also what
 * decides which scorecard scores ({@link ScorecardGovernance}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelGovernanceService implements ScorecardGovernance {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern PROTECTED = Pattern.compile("(^|[^A-Z])(AGE|SEX|DOB)([^A-Z]|$)|GENDER|BIRTH|REGION|RELIGION|ETHNIC|TRIBE|MARITAL|DISAB|NATIONALITY");
    private static final Set<String> FAVOURABLE_BANDS = Set.of("A", "B", "C");
    private static final int MIN_GROUP = 10, MIN_DEFAULTS = 5, BACKTEST_MONTHS = 24, RECENT_DAYS = 90, PSI_DAYS = 30, TASK_DAYS = 10;

    private final GovernedModelRepository modelRepository;
    private final ModelVersionRepository versionRepository;
    private final ValidationReportRepository reportRepository;
    private final ModelMetricRepository metricRepository;
    private final ModelTaskRepository taskRepository;
    private final ScorecardRepository scorecardRepository;
    private final ScorecardBacktest backtest;
    private final ApplicationEventPublisher eventPublisher;

    public record ModelApproved(UUID tenantId, UUID modelId, UUID versionId, String code, int version, ModelVersion.Decision decision, UUID decidedBy) {
    }

    public record ModelDriftDetected(UUID tenantId, UUID modelId, UUID versionId, String code, int version, String breaches) {
    }

    public record ModelRolledBack(UUID tenantId, UUID modelId, String code, int fromVersion, Integer toVersion, String reason, boolean automatic) {
    }

    public record ModelCard(String code, String name, GovernedModel.Type type, String purpose, GovernedModel.RiskTier riskTier, String dataSources,
                            String features, String intendedPopulation, UUID ownerId) {
    }

    public record Thresholds(BigDecimal psiWarn, BigDecimal psiBreach, BigDecimal giniFloor, BigDecimal fairnessFloor, Integer minSample,
                             Integer minShadowDays, Boolean autoRollback, String reason) {
    }

    /** artefactUri is filled in for a scorecard ("scorecard:v4"). */
    public record VersionRequest(Integer scorecardVersion, String artefactUri, String changeSummary, String dataLineage) {
    }

    public record Finding(String severity, String text) {
    }

    /** What the validator measured for a model the system cannot re-score itself. */
    public record Measured(BigDecimal auc, BigDecimal psi, Integer sampleSize, Integer outcomeSample, Integer defaults,
                           Map<String, Map<String, BigDecimal>> approvalRateByGroup) {
    }

    /** outcome is the validator's recommendation; the system takes the stricter of it and what the findings require. */
    public record ValidationRequest(ValidationReport.Outcome outcome, String summary, String explanationQuality, List<Finding> findings, Measured measured) {
    }

    public record DecisionRequest(ModelVersion.Decision decision, String conditions, String committeeMinute, String reason) {
    }

    public enum Mode { SHADOW, CHALLENGER, CHAMPION }

    public record DeployRequest(Mode mode, String reason) {
    }

    public record BandOutcome(String band, int n, int withOutcome, int bad, BigDecimal badRatePercent) {
    }

    /**
     * @param liveAuc  the AUC of the scores that actually decided, on the same loans: what the version is compared with
     * @param baseline band shares over the whole sample, stored as the stability baseline when validated
     */
    public record Backtest(int version, LocalDate from, LocalDate to, int sample, int withOutcome, int defaults, BigDecimal auc, BigDecimal gini,
                           BigDecimal liveAuc, BigDecimal liveGini, int devSample, int recentSample, BigDecimal psiDevVsRecent,
                           Map<String, BigDecimal> baseline, List<BandOutcome> byBand, ModelMath.Fairness fairness, int changedBand, List<Finding> findings) {
    }

    public record VersionView(ModelVersion version, ValidationReport validation, ModelMetric lastMetric) {
    }

    public record ModelView(GovernedModel model, List<VersionView> versions, Integer champion, List<Integer> shadows, String scoring, long openTasks) {
    }

    /** Reported values for a model the system cannot re-score (BP-62 step 6). */
    public record MetricReport(LocalDate date, BigDecimal psi, Integer psiSample, BigDecimal gini, Integer giniSample,
                               Map<String, Map<String, BigDecimal>> approvalRateByGroup) {
    }

    public record TaskClose(String resolution) {
    }

    // ---------------------------------------------------------------- 1 register

    @Transactional
    public ModelView register(ModelCard r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.code()) || blank(r.name()) || r.type() == null || blank(r.purpose()) || r.riskTier() == null || blank(r.dataSources())
                || blank(r.features()) || blank(r.intendedPopulation())) {
            throw new AfriException("A model card needs code, name, type, purpose, risk tier, data sources, features and intended population", ResponseEnum.VALIDATION_ERROR);
        }
        String code = r.code().trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z0-9_]{2,40}")) throw new AfriException("Code: 2-40 letters, digits or _", ResponseEnum.VALIDATION_ERROR);
        if (modelRepository.existsByTenantIdAndCode(tenantId, code)) throw new AfriException("Model " + code + " is already registered", ResponseEnum.VALIDATION_ERROR);
        if (r.type() == GovernedModel.Type.CREDIT_SCORECARD
                && modelRepository.findFirstByTenantIdAndTypeAndStatus(tenantId, r.type(), GovernedModel.Status.ACTIVE).isPresent()) {
            throw new AfriException("The institution's credit scorecard is already registered; add a version to it", ResponseEnum.VALIDATION_ERROR);
        }
        GovernedModel m = new GovernedModel();
        m.setTenantId(tenantId);
        m.setCode(code);
        m.setName(r.name().trim());
        m.setType(r.type());
        m.setPurpose(r.purpose().trim());
        m.setRiskTier(r.riskTier());
        m.setDataSources(r.dataSources().trim());
        m.setFeatures(r.features().trim());
        m.setIntendedPopulation(r.intendedPopulation().trim());
        m.setOwnerId(r.ownerId() != null ? r.ownerId() : ctx.userId());
        if (r.riskTier() != GovernedModel.RiskTier.HIGH) m.setMinShadowDays(0);
        m.setCreatedBy(ctx.userId());
        modelRepository.save(m);
        log.info("Model {} ({}, {} risk) registered in tenant {} by {}, owner {}", code, r.type(), r.riskTier(), tenantId, ctx.userId(), m.getOwnerId());
        return view(m);
    }

    /** Not by the owner: whoever answers for the model does not loosen its own monitoring. */
    @Transactional
    public ModelView setThresholds(UUID modelId, Thresholds t, AuthContext ctx) {
        GovernedModel m = model(modelId, ctx);
        if (t == null || blank(t.reason())) throw new AfriException("Say why the thresholds change", ResponseEnum.VALIDATION_ERROR);
        if (ctx.userId().equals(m.getOwnerId())) throw new AfriException("The model owner cannot change the model's own thresholds", ResponseEnum.FORBIDDEN);
        BigDecimal warn = t.psiWarn() != null ? t.psiWarn() : m.getPsiWarn(), breach = t.psiBreach() != null ? t.psiBreach() : m.getPsiBreach();
        if (warn.signum() <= 0 || breach.compareTo(warn) <= 0) throw new AfriException("PSI: 0 < warning < breach", ResponseEnum.VALIDATION_ERROR);
        BigDecimal gini = t.giniFloor() != null ? t.giniFloor() : m.getGiniFloor(), fair = t.fairnessFloor() != null ? t.fairnessFloor() : m.getFairnessFloor();
        if (gini.signum() < 0 || gini.compareTo(BigDecimal.ONE) >= 0 || fair.signum() <= 0 || fair.compareTo(BigDecimal.ONE) > 0) {
            throw new AfriException("Gini floor 0 to 1 and fairness floor above 0 up to 1", ResponseEnum.VALIDATION_ERROR);
        }
        int sample = t.minSample() != null ? t.minSample() : m.getMinSample(), shadow = t.minShadowDays() != null ? t.minShadowDays() : m.getMinShadowDays();
        if (sample < 10 || shadow < 0) throw new AfriException("Minimum sample at least 10 and shadow days not negative", ResponseEnum.VALIDATION_ERROR);
        if (m.getRiskTier() == GovernedModel.RiskTier.HIGH && shadow < 7) {
            throw new AfriException("A high-risk model runs in shadow at least 7 days before it decides", ResponseEnum.VALIDATION_ERROR);
        }
        log.info("Model {} thresholds changed by {} ({}): PSI {}/{} -> {}/{}, Gini {} -> {}, fairness {} -> {}, sample {} -> {}, shadow {} -> {} days, rollback {} -> {}",
                m.getCode(), ctx.userId(), t.reason().trim(), m.getPsiWarn(), m.getPsiBreach(), warn, breach, m.getGiniFloor(), gini, m.getFairnessFloor(), fair,
                m.getMinSample(), sample, m.getMinShadowDays(), shadow, m.isAutoRollback(), t.autoRollback() != null ? t.autoRollback() : m.isAutoRollback());
        m.setPsiWarn(warn);
        m.setPsiBreach(breach);
        m.setGiniFloor(gini);
        m.setFairnessFloor(fair);
        m.setMinSample(sample);
        m.setMinShadowDays(shadow);
        if (t.autoRollback() != null) m.setAutoRollback(t.autoRollback());
        return view(modelRepository.save(m));
    }

    @Transactional(readOnly = true)
    public List<ModelView> models(AuthContext ctx) {
        return modelRepository.findByTenantIdOrderByCode(requireTenant(ctx)).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ModelView get(UUID modelId, AuthContext ctx) {
        return view(model(modelId, ctx));
    }

    // ---------------------------------------------------------------- 2 develop: a versioned artefact

    @Transactional
    public VersionView addVersion(UUID modelId, VersionRequest r, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        if (r == null || blank(r.changeSummary()) || blank(r.dataLineage())) {
            throw new AfriException("Describe the change and the data lineage (what it was built and tested on)", ResponseEnum.VALIDATION_ERROR);
        }
        ModelVersion v = new ModelVersion();
        if (m.getType() == GovernedModel.Type.CREDIT_SCORECARD) {
            if (r.scorecardVersion() == null) throw new AfriException("Name the scorecard version", ResponseEnum.VALIDATION_ERROR);
            int sv = r.scorecardVersion();
            if (sv != 0) {
                Scorecard s = scorecardRepository.findByTenantIdAndVersion(m.getTenantId(), sv)
                        .orElseThrow(() -> new AfriException("No scorecard version " + sv, ResponseEnum.NOT_FOUND));
                if (s.getStatus() == Scorecard.Status.REJECTED) throw new AfriException("Scorecard version " + sv + " was rejected", ResponseEnum.VALIDATION_ERROR);
            }
            if (versionRepository.findByModelIdOrderByVersionDesc(m.getId()).stream().anyMatch(x -> Integer.valueOf(sv).equals(x.getScorecardVersion())
                    && x.getStatus() != ModelVersion.Status.RETIRED && x.getStatus() != ModelVersion.Status.REJECTED)) {
                throw new AfriException("Scorecard version " + sv + " is already a version of this model", ResponseEnum.VALIDATION_ERROR);
            }
            v.setScorecardVersion(sv);
            v.setArtefactUri(sv == 0 ? "scorecard:built-in" : "scorecard:v" + sv);
        } else {
            if (blank(r.artefactUri())) throw new AfriException("Give where the artefact is kept", ResponseEnum.VALIDATION_ERROR);
            v.setArtefactUri(r.artefactUri().trim());
        }
        v.setTenantId(m.getTenantId());
        v.setModelId(m.getId());
        v.setVersion(versionRepository.findFirstByModelIdOrderByVersionDesc(m.getId()).map(x -> x.getVersion() + 1).orElse(1));
        v.setChangeSummary(r.changeSummary().trim());
        v.setDataLineage(r.dataLineage().trim());
        v.setCreatedBy(ctx.userId());
        versionRepository.save(v);
        log.info("Model {} version {} ({}) added by {}", m.getCode(), v.getVersion(), v.getArtefactUri(), ctx.userId());
        return versionView(v);
    }

    @Transactional(readOnly = true)
    public VersionView version(UUID modelId, int version, AuthContext ctx) {
        return versionView(version(model(modelId, ctx), version));
    }

    // ---------------------------------------------------------------- 3 validate

    /** The back-test a validator works from: the version re-scoring the last 24 months of applications. */
    @Transactional(readOnly = true)
    public Backtest backtest(UUID modelId, int version, AuthContext ctx) {
        GovernedModel m = model(modelId, ctx);
        return backtest(m, version(m, version), LocalDate.now());
    }

    @Transactional
    public VersionView validate(UUID modelId, int version, ValidationRequest r, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        ModelVersion v = version(m, version);
        if (v.getStatus() != ModelVersion.Status.DEVELOPED && v.getStatus() != ModelVersion.Status.VALIDATION_FAILED) {
            throw new AfriException("Version " + version + " is " + v.getStatus() + "; only a developed or failed version is validated", ResponseEnum.VALIDATION_ERROR);
        }
        if (ctx.userId().equals(m.getOwnerId()) || ctx.userId().equals(v.getCreatedBy())) {
            throw new AfriException("Validation is independent: not by the model owner or whoever built the version", ResponseEnum.FORBIDDEN);
        }
        if (r == null || blank(r.summary()) || blank(r.explanationQuality())) {
            throw new AfriException("Give the summary and the assessment of explanation quality", ResponseEnum.VALIDATION_ERROR);
        }
        ValidationReport rep = new ValidationReport();
        rep.setTenantId(m.getTenantId());
        rep.setVersionId(v.getId());
        rep.setValidatorId(ctx.userId());
        List<Finding> findings = new ArrayList<>();
        if (m.getType() == GovernedModel.Type.CREDIT_SCORECARD) {
            Backtest b = backtest(m, v, LocalDate.now());
            rep.setAuc(b.auc());
            rep.setGini(b.gini());
            rep.setPsi(b.psiDevVsRecent());
            rep.setSampleSize(b.sample());
            rep.setOutcomeSample(b.withOutcome());
            rep.setDefaults(b.defaults());
            rep.setBackTest(JSON.writeValueAsString(Map.of("from", b.from().toString(), "to", b.to().toString(), "liveAuc", String.valueOf(b.liveAuc()),
                    "byBand", b.byBand(), "changedBand", b.changedBand(), "devSample", b.devSample(), "recentSample", b.recentSample())));
            rep.setFairness(JSON.writeValueAsString(b.fairness()));
            rep.setFairnessMinRatio(b.fairness().minRatio());
            findings.addAll(b.findings());
            v.setBaseline(JSON.writeValueAsString(b.baseline()));
        } else {
            Measured x = r.measured();
            if (x == null || x.auc() == null || x.sampleSize() == null) throw new AfriException("Give the measured AUC and sample size", ResponseEnum.VALIDATION_ERROR);
            if (x.auc().compareTo(BigDecimal.ZERO) < 0 || x.auc().compareTo(BigDecimal.ONE) > 0) throw new AfriException("AUC is between 0 and 1", ResponseEnum.VALIDATION_ERROR);
            rep.setAuc(x.auc().setScale(4, RoundingMode.HALF_UP));
            rep.setGini(ModelMath.gini(rep.getAuc()));
            rep.setPsi(x.psi());
            rep.setSampleSize(x.sampleSize());
            rep.setOutcomeSample(Optional.ofNullable(x.outcomeSample()).orElse(x.sampleSize()));
            rep.setDefaults(Optional.ofNullable(x.defaults()).orElse(0));
            if (x.approvalRateByGroup() != null) {
                rep.setFairness(JSON.writeValueAsString(x.approvalRateByGroup()));
                rep.setFairnessMinRatio(minRatio(x.approvalRateByGroup()));
            } else {
                findings.add(new Finding("HIGH", "No fairness test by gender, age and region"));
            }
            findings.addAll(judge(m, rep.getGini(), rep.getOutcomeSample(), rep.getDefaults(), rep.getPsi(), rep.getFairnessMinRatio(), null));
            if (PROTECTED.matcher(m.getFeatures().toUpperCase(Locale.ROOT)).find()) {
                findings.add(new Finding("HIGH", "The card lists a protected attribute among the features: " + m.getFeatures()));
            }
        }
        if (r.findings() != null) {
            for (Finding f : r.findings()) {
                if (f == null || blank(f.text())) continue;
                String sev = f.severity() == null ? "MEDIUM" : f.severity().trim().toUpperCase(Locale.ROOT);
                if (!Set.of("HIGH", "MEDIUM", "LOW").contains(sev)) throw new AfriException("Finding severity: HIGH, MEDIUM or LOW", ResponseEnum.VALIDATION_ERROR);
                findings.add(new Finding(sev, "validator: " + f.text().trim()));
            }
        }
        ValidationReport.Outcome required = findings.stream().anyMatch(f -> "HIGH".equals(f.severity())) ? ValidationReport.Outcome.FAIL
                : findings.isEmpty() ? ValidationReport.Outcome.PASS : ValidationReport.Outcome.PASS_WITH_FINDINGS;
        ValidationReport.Outcome outcome = r.outcome() != null && r.outcome().ordinal() > required.ordinal() ? r.outcome() : required;
        rep.setFindings(JSON.writeValueAsString(findings));
        rep.setOutcome(outcome);
        rep.setSummary(r.summary().trim());
        rep.setExplanationQuality(r.explanationQuality().trim());
        rep.setCreatedBy(ctx.userId());
        reportRepository.save(rep);
        v.setValidationReportId(rep.getId());
        v.setStatus(outcome == ValidationReport.Outcome.FAIL ? ModelVersion.Status.VALIDATION_FAILED : ModelVersion.Status.VALIDATED);
        versionRepository.save(v);
        log.info("Model {} v{} validated by {}: {} (AUC {}, Gini {}, PSI {}, fairness {}, {} finding(s))", m.getCode(), v.getVersion(), ctx.userId(), outcome,
                rep.getAuc(), rep.getGini(), rep.getPsi(), rep.getFairnessMinRatio(), findings.size());
        return versionView(v);
    }

    // ---------------------------------------------------------------- 4 approve

    @Transactional
    public VersionView decide(UUID modelId, int version, DecisionRequest r, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        ModelVersion v = version(m, version);
        if (r == null || r.decision() == null) throw new AfriException("Approve, approve with conditions, or reject", ResponseEnum.VALIDATION_ERROR);
        boolean reject = r.decision() == ModelVersion.Decision.REJECT;
        if (!(v.getStatus() == ModelVersion.Status.VALIDATED || reject && (v.getStatus() == ModelVersion.Status.VALIDATION_FAILED
                || v.getStatus() == ModelVersion.Status.DEVELOPED))) {
            throw new AfriException("Version " + version + " is " + v.getStatus() + (v.getStatus() == ModelVersion.Status.VALIDATION_FAILED
                    ? ": a failed validation cannot be approved, only rejected or validated again" : "; the committee decides on a validated version"),
                    ResponseEnum.VALIDATION_ERROR);
        }
        ValidationReport rep = v.getValidationReportId() == null ? null : reportRepository.findById(v.getValidationReportId()).orElse(null);
        Set<UUID> involved = new HashSet<>(Arrays.asList(m.getOwnerId(), v.getCreatedBy(), rep == null ? null : rep.getValidatorId()));
        if (involved.contains(ctx.userId())) {
            throw new AfriException("The committee decision is by someone other than the owner, the developer and the validator", ResponseEnum.FORBIDDEN);
        }
        if (r.decision() == ModelVersion.Decision.APPROVE_WITH_CONDITIONS && blank(r.conditions())) {
            throw new AfriException("Give the conditions", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.decision() == ModelVersion.Decision.APPROVE && rep != null && rep.getOutcome() == ValidationReport.Outcome.PASS_WITH_FINDINGS && blank(r.conditions())
                && blank(r.reason())) {
            throw new AfriException("The validation has findings: approve with conditions, or say why none are needed", ResponseEnum.VALIDATION_ERROR);
        }
        if (m.getRiskTier() == GovernedModel.RiskTier.HIGH && blank(r.committeeMinute())) {
            throw new AfriException("A high-risk model is decided in a minuted committee meeting: give the minute", ResponseEnum.VALIDATION_ERROR);
        }
        if (reject && blank(r.reason())) throw new AfriException("Say why it is rejected", ResponseEnum.VALIDATION_ERROR);
        v.setDecision(r.decision());
        v.setDecidedBy(ctx.userId());
        v.setConditions(blank(r.conditions()) ? null : r.conditions().trim());
        v.setCommitteeMinute(blank(r.committeeMinute()) ? null : r.committeeMinute().trim());
        v.setDecisionReason(blank(r.reason()) ? null : r.reason().trim());
        if (reject) {
            v.setStatus(ModelVersion.Status.REJECTED);
            if (v.getScorecardVersion() != null && v.getScorecardVersion() > 0) {
                scorecardRepository.findByTenantIdAndVersion(m.getTenantId(), v.getScorecardVersion()).filter(s -> s.getStatus() == Scorecard.Status.DRAFT)
                        .ifPresent(s -> s.setStatus(Scorecard.Status.REJECTED));
            }
            log.info("Model {} v{} rejected by {}: {}", m.getCode(), v.getVersion(), ctx.userId(), r.reason());
        } else {
            v.setStatus(ModelVersion.Status.APPROVED);
            v.setApprovedAt(LocalDateTime.now());
            log.info("MODEL_APPROVED {} v{} by {} ({}{})", m.getCode(), v.getVersion(), ctx.userId(), r.decision(), v.getConditions() == null ? "" : ": " + v.getConditions());
            eventPublisher.publishEvent(new ModelApproved(m.getTenantId(), m.getId(), v.getId(), m.getCode(), v.getVersion(), r.decision(), ctx.userId()));
        }
        versionRepository.save(v);
        return versionView(v);
    }

    // ---------------------------------------------------------------- 5 deploy

    @Transactional
    public VersionView deploy(UUID modelId, int version, DeployRequest r, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        ModelVersion v = version(m, version);
        if (r == null || r.mode() == null || blank(r.reason())) throw new AfriException("Give the mode (SHADOW, CHALLENGER, CHAMPION) and the reason", ResponseEnum.VALIDATION_ERROR);
        Set<ModelVersion.Status> deployable = r.mode() == Mode.CHAMPION
                ? EnumSet.of(ModelVersion.Status.APPROVED, ModelVersion.Status.SHADOW, ModelVersion.Status.CHALLENGER, ModelVersion.Status.SUPERSEDED)
                : EnumSet.of(ModelVersion.Status.APPROVED, ModelVersion.Status.SHADOW, ModelVersion.Status.CHALLENGER);
        if (!deployable.contains(v.getStatus())) {
            throw new AfriException("Only an approved version is deployed; version " + version + " is " + v.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDateTime now = LocalDateTime.now();
        if (r.mode() != Mode.CHAMPION) {
            v.setStatus(r.mode() == Mode.SHADOW ? ModelVersion.Status.SHADOW : ModelVersion.Status.CHALLENGER);
            if (v.getShadowSince() == null) v.setShadowSince(now);
        } else {
            ModelVersion current = versionRepository.findFirstByModelIdAndStatus(m.getId(), ModelVersion.Status.CHAMPION).orElse(null);
            // shadow first when it replaces a champion; with none (first deployment, or rule-based after a rollback) there is nothing to compare with
            if (current != null && v.getStatus() != ModelVersion.Status.SUPERSEDED && m.getMinShadowDays() > 0
                    && (v.getShadowSince() == null || v.getShadowSince().plusDays(m.getMinShadowDays()).isAfter(now))) {
                throw new AfriException("Run version " + version + " in shadow or as challenger for " + m.getMinShadowDays() + " days before it decides"
                        + (v.getShadowSince() == null ? "" : " (since " + v.getShadowSince().toLocalDate() + ")"), ResponseEnum.VALIDATION_ERROR);
            }
            ModelMetric last = lastMetric(v);
            if (last != null && last.getStatus() == ModelMetric.Status.BREACH) {
                throw new AfriException("Version " + version + " breached its thresholds on " + last.getMetricDate() + ": " + last.getBreaches(), ResponseEnum.VALIDATION_ERROR);
            }
            if (current != null) {
                current.setStatus(ModelVersion.Status.SUPERSEDED);
                versionRepository.save(current);
            }
            v.setStatus(ModelVersion.Status.CHAMPION);
            m.setGoverning(true);
            m.setRuleBased(false);
            modelRepository.save(m);
            syncScorecards(m, v);
        }
        v.setDeployedAt(now);
        v.setDeployedBy(ctx.userId());
        versionRepository.save(v);
        log.info("Model {} v{} deployed as {} by {}: {}", m.getCode(), v.getVersion(), r.mode(), ctx.userId(), r.reason());
        return versionView(v);
    }

    // ---------------------------------------------------------------- 7 act: roll back

    @Transactional
    public ModelView rollback(UUID modelId, String reason, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        if (blank(reason)) throw new AfriException("Say why it is rolled back", ResponseEnum.VALIDATION_ERROR);
        rollback(m, reason.trim(), ctx.userId(), false);
        return view(m);
    }

    /** The champion out; the last approved one back in, or rule-based scoring if there is none; a task for the owner. */
    void rollback(GovernedModel m, String reason, UUID actorId, boolean automatic) {
        ModelVersion champion = versionRepository.findFirstByModelIdAndStatus(m.getId(), ModelVersion.Status.CHAMPION)
                .orElseThrow(() -> new AfriException("Model " + m.getCode() + " has no champion to roll back", ResponseEnum.VALIDATION_ERROR));
        champion.setStatus(ModelVersion.Status.ROLLED_BACK);
        champion.setRolledBackAt(LocalDateTime.now());
        champion.setRollbackReason(reason);
        versionRepository.save(champion);
        ModelVersion previous = versionRepository.findFirstByModelIdAndStatusOrderByDeployedAtDesc(m.getId(), ModelVersion.Status.SUPERSEDED).orElse(null);
        if (previous != null) {
            previous.setStatus(ModelVersion.Status.CHAMPION);
            versionRepository.save(previous);
            m.setRuleBased(false);
        } else {
            m.setRuleBased(true);
        }
        modelRepository.save(m);
        syncScorecards(m, previous);
        String to = previous == null ? "rule-based scoring (every application to a person)" : "version " + previous.getVersion();
        log.warn("MODEL_ROLLED_BACK {} v{} -> {} ({} by {}): {}", m.getCode(), champion.getVersion(), to, automatic ? "automatically" : "by hand", actorId, reason);
        eventPublisher.publishEvent(new ModelRolledBack(m.getTenantId(), m.getId(), m.getCode(), champion.getVersion(), previous == null ? null : previous.getVersion(),
                reason, automatic));
        task(m, champion, "Version " + champion.getVersion() + " was rolled back to " + to + ": " + reason + ". Find the cause, fix or retire the version.");
    }

    // ---------------------------------------------------------------- 8 retire

    @Transactional
    public VersionView retireVersion(UUID modelId, int version, String reason, AuthContext ctx) {
        GovernedModel m = model(modelId, ctx);
        ModelVersion v = version(m, version);
        if (blank(reason)) throw new AfriException("Say why it is retired", ResponseEnum.VALIDATION_ERROR);
        if (v.getStatus() == ModelVersion.Status.CHAMPION) throw new AfriException("The champion decides: deploy another version or roll back first", ResponseEnum.VALIDATION_ERROR);
        if (v.getStatus() == ModelVersion.Status.RETIRED) return versionView(v);
        retire(m, v);
        log.info("Model {} v{} retired by {}: {}", m.getCode(), v.getVersion(), ctx.userId(), reason.trim());
        return versionView(v);
    }

    /** Withdrawn: every version retired, scoring rule-based for a scorecard; artefacts, reports and decisions are kept. */
    @Transactional
    public ModelView retireModel(UUID modelId, String reason, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        if (blank(reason)) throw new AfriException("Say why the model is withdrawn", ResponseEnum.VALIDATION_ERROR);
        versionRepository.findByModelIdOrderByVersionDesc(m.getId()).stream().filter(v -> v.getStatus() != ModelVersion.Status.RETIRED
                && v.getStatus() != ModelVersion.Status.REJECTED).forEach(v -> retire(m, v));
        m.setStatus(GovernedModel.Status.RETIRED);
        m.setRetiredAt(LocalDateTime.now());
        m.setRetireReason(reason.trim());
        m.setRuleBased(m.isGoverning());
        modelRepository.save(m);
        log.info("Model {} retired by {}: {}", m.getCode(), ctx.userId(), reason.trim());
        return view(m);
    }

    private void retire(GovernedModel m, ModelVersion v) {
        v.setStatus(ModelVersion.Status.RETIRED);
        v.setRetiredAt(LocalDateTime.now());
        versionRepository.save(v);
        if (v.getScorecardVersion() != null && v.getScorecardVersion() > 0) {
            scorecardRepository.findByTenantIdAndVersion(m.getTenantId(), v.getScorecardVersion()).filter(s -> s.getStatus() == Scorecard.Status.APPROVED)
                    .ifPresent(s -> s.setStatus(Scorecard.Status.RETIRED));
        }
    }

    // ---------------------------------------------------------------- 6 monitor

    /**
     * Measures every deployed version of the model for the day: stability daily, performance monthly (first of the
     * month), fairness quarterly (first day of a quarter), or all of them when forced. A breach of the champion
     * raises MODEL_DRIFT_DETECTED and, with automatic rollback on, rolls it back.
     */
    @Transactional
    public List<ModelMetric> monitor(UUID tenantId, UUID modelId, LocalDate date, boolean force, UUID actorId) {
        GovernedModel m = modelRepository.findByIdAndTenantId(modelId, tenantId).orElseThrow(() -> new AfriException("Model not found", ResponseEnum.NOT_FOUND));
        if (m.getStatus() != GovernedModel.Status.ACTIVE || m.getType() != GovernedModel.Type.CREDIT_SCORECARD) return List.of();
        LocalDate day = date == null ? LocalDate.now() : date;
        boolean performance = force || day.getDayOfMonth() == 1, fairness = force || day.getDayOfMonth() == 1 && (day.getMonthValue() - 1) % 3 == 0;
        List<ModelMetric> out = new ArrayList<>();
        // the champion last, so a breached challenger is known before the champion's rollback picks what to return to
        List<ModelVersion> deployed = new ArrayList<>(versionRepository.findByModelIdAndStatusIn(m.getId(),
                List.of(ModelVersion.Status.SHADOW, ModelVersion.Status.CHALLENGER, ModelVersion.Status.CHAMPION)));
        deployed.sort(Comparator.comparing(v -> v.getStatus() == ModelVersion.Status.CHAMPION));
        for (ModelVersion v : deployed) {
            ScoringModel.Config config = config(m, v);
            Map<String, BigDecimal> baseline = v.getBaseline() == null ? null : JSON.readValue(v.getBaseline(), Map.class);
            List<ScorecardBacktest.Row> recent = backtest.sample(m.getTenantId(), config, day.minusDays(PSI_DAYS - 1), day);
            BigDecimal psi = baseline == null ? null : ModelMath.psi(toDecimals(baseline), ModelMath.bandCounts(recent.stream().map(ScorecardBacktest.Row::band).toList()));
            BigDecimal gini = null;
            int giniSample = 0, defaults = 0;
            if (performance) {
                List<ScorecardBacktest.Row> observed = backtest.sample(m.getTenantId(), config, day.minusMonths(BACKTEST_MONTHS), day).stream()
                        .filter(x -> x.bad() != null).toList();
                giniSample = observed.size();
                defaults = (int) observed.stream().filter(ScorecardBacktest.Row::bad).count();
                gini = ModelMath.gini(ModelMath.auc(observed.stream().map(ScorecardBacktest.Row::score).toList(), observed.stream().map(ScorecardBacktest.Row::bad).toList()));
            }
            ModelMath.Fairness fair = null;
            if (fairness) {
                List<ScorecardBacktest.Row> quarter = backtest.sample(m.getTenantId(), config, day.minusDays(RECENT_DAYS - 1), day);
                fair = ModelMath.fairness(quarter.stream().map(ScorecardBacktest.Row::groups).toList(),
                        quarter.stream().map(x -> FAVOURABLE_BANDS.contains(x.band())).toList(), MIN_GROUP);
            }
            BigDecimal overrides = null;
            if (v.getStatus() == ModelVersion.Status.CHAMPION) {
                List<ScorecardBacktest.Row> decided = recent.stream().filter(x -> x.liveVersion() == v.getScorecardVersion() && x.humanDecision() != null).toList();
                overrides = decided.isEmpty() ? null : BigDecimal.valueOf(decided.stream().filter(ScorecardBacktest.Row::overridden).count() * 100.0 / decided.size())
                        .setScale(2, RoundingMode.HALF_UP);
            }
            out.add(record(m, v, day, psi, recent.size(), gini, giniSample, defaults, fair == null ? null : JSON.writeValueAsString(fair.groups()),
                    fair == null ? null : fair.minRatio(), overrides, actorId));
        }
        return out;
    }

    /** For a model the system cannot measure itself, the owner's team reports the figures; they are judged the same way. */
    @Transactional
    public ModelMetric report(UUID modelId, int version, MetricReport r, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        ModelVersion v = version(m, version);
        if (m.getType() == GovernedModel.Type.CREDIT_SCORECARD) throw new AfriException("The scorecard is measured by the system", ResponseEnum.VALIDATION_ERROR);
        if (!EnumSet.of(ModelVersion.Status.SHADOW, ModelVersion.Status.CHALLENGER, ModelVersion.Status.CHAMPION).contains(v.getStatus())) {
            throw new AfriException("Only a deployed version is monitored", ResponseEnum.VALIDATION_ERROR);
        }
        if (r == null || r.psi() == null && r.gini() == null && r.approvalRateByGroup() == null) throw new AfriException("Give PSI, Gini or approval rates", ResponseEnum.VALIDATION_ERROR);
        return record(m, v, r.date() == null ? LocalDate.now() : r.date(), r.psi(), Optional.ofNullable(r.psiSample()).orElse(0), r.gini(),
                Optional.ofNullable(r.giniSample()).orElse(0), MIN_DEFAULTS, r.approvalRateByGroup() == null ? null : JSON.writeValueAsString(r.approvalRateByGroup()),
                r.approvalRateByGroup() == null ? null : minRatio(r.approvalRateByGroup()), null, ctx.userId());
    }

    @Transactional
    public List<ModelMetric> monitorNow(UUID modelId, AuthContext ctx) {
        GovernedModel m = active(model(modelId, ctx));
        return monitor(m.getTenantId(), m.getId(), LocalDate.now(), true, ctx.userId());
    }

    @Transactional(readOnly = true)
    public List<ModelMetric> metrics(UUID modelId, LocalDate from, LocalDate to, AuthContext ctx) {
        GovernedModel m = model(modelId, ctx);
        LocalDate end = to == null ? LocalDate.now() : to;
        return metricRepository.findByModelIdAndMetricDateBetweenOrderByMetricDateDesc(m.getId(), from == null ? end.minusDays(90) : from, end);
    }

    private ModelMetric record(GovernedModel m, ModelVersion v, LocalDate day, BigDecimal psi, int psiSample, BigDecimal gini, int giniSample, int defaults,
                               String groups, BigDecimal fairness, BigDecimal overrides, UUID actorId) {
        ModelMetric x = metricRepository.findByVersionIdAndMetricDate(v.getId(), day).orElseGet(ModelMetric::new);
        x.setTenantId(m.getTenantId());
        x.setModelId(m.getId());
        x.setVersionId(v.getId());
        x.setMetricDate(day);
        x.setPsi(psi);
        x.setPsiSample(psiSample);
        if (gini != null || x.getGini() == null) {
            x.setGini(gini);
            x.setGiniSample(giniSample);
        }
        if (groups != null) {
            x.setApprovalRateByGroup(groups);
            x.setFairnessMinRatio(fairness);
        }
        x.setOverrideRate(overrides);
        List<String> breaches = new ArrayList<>(), warnings = new ArrayList<>();
        boolean judged = false;
        if (psi != null && psiSample >= m.getMinSample()) {
            judged = true;
            if (psi.compareTo(m.getPsiBreach()) > 0) breaches.add("PSI " + psi + " above " + m.getPsiBreach());
            else if (psi.compareTo(m.getPsiWarn()) > 0) warnings.add("PSI " + psi + " above " + m.getPsiWarn());
        }
        if (gini != null && giniSample >= m.getMinSample() && defaults >= MIN_DEFAULTS) {
            judged = true;
            if (gini.compareTo(m.getGiniFloor()) < 0) breaches.add("Gini " + gini + " below " + m.getGiniFloor());
        }
        if (fairness != null) {
            judged = true;
            if (fairness.compareTo(m.getFairnessFloor()) < 0) breaches.add("approval-rate ratio " + fairness + " below " + m.getFairnessFloor());
        }
        x.setStatus(!breaches.isEmpty() ? ModelMetric.Status.BREACH : !warnings.isEmpty() ? ModelMetric.Status.WARN : judged ? ModelMetric.Status.OK
                : ModelMetric.Status.INSUFFICIENT_DATA);
        List<String> all = new ArrayList<>(breaches);
        all.addAll(warnings);
        x.setBreaches(all.isEmpty() ? null : String.join("; ", all));
        x.setCreatedBy(actorId);
        metricRepository.save(x);
        if (x.getStatus() == ModelMetric.Status.BREACH) {
            log.warn("MODEL_DRIFT_DETECTED {} v{} ({}) on {}: {}", m.getCode(), v.getVersion(), v.getStatus(), day, x.getBreaches());
            eventPublisher.publishEvent(new ModelDriftDetected(m.getTenantId(), m.getId(), v.getId(), m.getCode(), v.getVersion(), x.getBreaches()));
            if (v.getStatus() == ModelVersion.Status.CHAMPION && m.isAutoRollback()) {
                rollback(m, "thresholds breached on " + day + ": " + x.getBreaches(), actorId, true);
            } else {
                task(m, v, "Version " + v.getVersion() + " (" + v.getStatus() + ") breached its thresholds on " + day + ": " + x.getBreaches()
                        + (v.getStatus() == ModelVersion.Status.CHAMPION ? ". Automatic rollback is off: decide whether to roll back." : ". It cannot be promoted until fixed."));
            }
        } else if (x.getStatus() == ModelMetric.Status.WARN) {
            task(m, v, "Version " + v.getVersion() + " is drifting (" + day + "): " + x.getBreaches() + ". Investigate before it breaches.");
        }
        return x;
    }

    // ---------------------------------------------------------------- owner tasks

    @Transactional(readOnly = true)
    public List<ModelTask> openTasks(AuthContext ctx) {
        return taskRepository.findByTenantIdAndClosedAtIsNullOrderByDueOn(requireTenant(ctx));
    }

    @Transactional
    public ModelTask closeTask(UUID taskId, TaskClose r, AuthContext ctx) {
        ModelTask t = taskRepository.findByIdAndTenantId(taskId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Task not found", ResponseEnum.NOT_FOUND));
        if (t.getClosedAt() != null) throw new AfriException("The task is already closed", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.resolution())) throw new AfriException("Say what was done", ResponseEnum.VALIDATION_ERROR);
        t.setClosedAt(LocalDateTime.now());
        t.setClosedBy(ctx.userId());
        t.setResolution(r.resolution().trim());
        return taskRepository.save(t);
    }

    private void task(GovernedModel m, ModelVersion v, String problem) {
        if (taskRepository.existsByModelIdAndVersionIdAndClosedAtIsNull(m.getId(), v.getId())) return; // the owner is already on it
        ModelTask t = new ModelTask();
        t.setTenantId(m.getTenantId());
        t.setModelId(m.getId());
        t.setVersionId(v.getId());
        t.setOwnerId(m.getOwnerId());
        t.setDueOn(LocalDate.now().plusDays(TASK_DAYS));
        t.setProblem(problem.length() > 1000 ? problem.substring(0, 1000) : problem);
        taskRepository.save(t);
    }

    // ---------------------------------------------------------------- which scorecard scores (FR-CMP-06)

    @Override
    @Transactional(readOnly = true)
    public Optional<Selection> select(UUID tenantId) {
        GovernedModel m = modelRepository.findFirstByTenantIdAndTypeAndStatus(tenantId, GovernedModel.Type.CREDIT_SCORECARD, GovernedModel.Status.ACTIVE).orElse(null);
        if (m == null || !m.isGoverning()) {
            // a withdrawn scorecard model leaves rule-based scoring until a new one has a champion
            GovernedModel last = modelRepository.findFirstByTenantIdAndTypeOrderByCreatedAtDesc(tenantId, GovernedModel.Type.CREDIT_SCORECARD)
                    .filter(x -> x.getStatus() == GovernedModel.Status.RETIRED && x.isGoverning()).orElse(null);
            if (last == null) return Optional.empty();
            return Optional.of(new Selection(null, List.of(), "scorecard model withdrawn"));
        }
        List<ModelVersion> deployed = versionRepository.findByModelIdAndStatusIn(m.getId(),
                List.of(ModelVersion.Status.CHAMPION, ModelVersion.Status.SHADOW, ModelVersion.Status.CHALLENGER));
        List<Integer> shadows = deployed.stream().filter(v -> v.getStatus() != ModelVersion.Status.CHAMPION).map(ModelVersion::getScorecardVersion).sorted().toList();
        Integer champion = deployed.stream().filter(v -> v.getStatus() == ModelVersion.Status.CHAMPION).map(ModelVersion::getScorecardVersion).findFirst().orElse(null);
        return Optional.of(new Selection(champion, shadows, champion == null ? "model " + m.getCode() + " rolled back with no approved version" : m.getCode()));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean registered(UUID tenantId) {
        return modelRepository.findFirstByTenantIdAndTypeAndStatus(tenantId, GovernedModel.Type.CREDIT_SCORECARD, GovernedModel.Status.ACTIVE).isPresent();
    }

    /** The scorecards' own statuses follow: the champion's is APPROVED, any other approved one RETIRED. */
    private void syncScorecards(GovernedModel m, ModelVersion champion) {
        if (m.getType() != GovernedModel.Type.CREDIT_SCORECARD) return;
        Integer keep = champion == null ? null : champion.getScorecardVersion();
        for (Scorecard s : scorecardRepository.findByTenantIdOrderByVersionDesc(m.getTenantId())) {
            if (keep != null && s.getVersion() == keep) {
                if (s.getStatus() != Scorecard.Status.APPROVED) {
                    s.setStatus(Scorecard.Status.APPROVED);
                    s.setApprovedBy(champion.getDecidedBy());
                    s.setApprovedAt(champion.getApprovedAt());
                }
            } else if (s.getStatus() == Scorecard.Status.APPROVED) {
                s.setStatus(Scorecard.Status.RETIRED);
            }
            scorecardRepository.save(s);
        }
    }

    // ---------------------------------------------------------------- back-test (BP-62 step 3)

    Backtest backtest(GovernedModel m, ModelVersion v, LocalDate today) {
        if (m.getType() != GovernedModel.Type.CREDIT_SCORECARD) throw new AfriException("Only the scorecard is back-tested by the system", ResponseEnum.VALIDATION_ERROR);
        ScoringModel.Config config = config(m, v);
        LocalDate from = today.minusMonths(BACKTEST_MONTHS);
        List<ScorecardBacktest.Row> rows = backtest.sample(m.getTenantId(), config, from, today);
        List<ScorecardBacktest.Row> observed = rows.stream().filter(x -> x.bad() != null).toList();
        int defaults = (int) observed.stream().filter(ScorecardBacktest.Row::bad).count();
        BigDecimal auc = ModelMath.auc(observed.stream().map(ScorecardBacktest.Row::score).toList(), observed.stream().map(ScorecardBacktest.Row::bad).toList());
        BigDecimal liveAuc = ModelMath.auc(observed.stream().map(ScorecardBacktest.Row::liveScore).toList(), observed.stream().map(ScorecardBacktest.Row::bad).toList());
        LocalDateTime cut = today.minusDays(RECENT_DAYS).atStartOfDay();
        List<ScorecardBacktest.Row> dev = rows.stream().filter(x -> x.at().isBefore(cut)).toList(), recent = rows.stream().filter(x -> !x.at().isBefore(cut)).toList();
        BigDecimal psi = dev.size() >= m.getMinSample() && recent.size() >= m.getMinSample()
                ? ModelMath.psi(ModelMath.shares(ModelMath.bandCounts(dev.stream().map(ScorecardBacktest.Row::band).toList())),
                ModelMath.bandCounts(recent.stream().map(ScorecardBacktest.Row::band).toList())) : null;
        List<BandOutcome> byBand = new ArrayList<>();
        for (String band : ModelMath.BANDS) {
            List<ScorecardBacktest.Row> in = rows.stream().filter(x -> band.equals(x.band())).toList();
            int with = (int) in.stream().filter(x -> x.bad() != null).count(), bad = (int) in.stream().filter(x -> Boolean.TRUE.equals(x.bad())).count();
            byBand.add(new BandOutcome(band, in.size(), with, bad, with == 0 ? null : BigDecimal.valueOf(bad * 100.0 / with).setScale(2, RoundingMode.HALF_UP)));
        }
        ModelMath.Fairness fairness = ModelMath.fairness(rows.stream().map(ScorecardBacktest.Row::groups).toList(),
                rows.stream().map(x -> FAVOURABLE_BANDS.contains(x.band())).toList(), MIN_GROUP);
        int changed = (int) rows.stream().filter(x -> !x.band().equals(x.liveBand())).count();

        List<Finding> findings = new ArrayList<>(judge(m, ModelMath.gini(auc), observed.size(), defaults, psi, fairness.minRatio(), fairness.worst()));
        if (rows.size() < m.getMinSample()) findings.add(new Finding("MEDIUM", "Only " + rows.size() + " applications scored in the last " + BACKTEST_MONTHS + " months"));
        if (psi == null) findings.add(new Finding("LOW", "Too few applications before and after " + cut.toLocalDate() + " to measure stability (" + dev.size()
                + " and " + recent.size() + ")"));
        if (auc != null && liveAuc != null && auc.compareTo(liveAuc.subtract(new BigDecimal("0.03"))) < 0) {
            findings.add(new Finding("MEDIUM", "Discriminates worse than the scorecard that decided (AUC " + auc + " against " + liveAuc + ")"));
        }
        for (int i = 1; i < byBand.size(); i++) {
            BandOutcome better = byBand.get(i - 1), worse = byBand.get(i);
            if (better.badRatePercent() != null && worse.badRatePercent() != null && better.withOutcome() >= MIN_GROUP && worse.withOutcome() >= MIN_GROUP
                    && better.badRatePercent().compareTo(worse.badRatePercent()) > 0) {
                findings.add(new Finding("MEDIUM", "Band " + better.band() + " defaults more than band " + worse.band() + " (" + better.badRatePercent() + "% against "
                        + worse.badRatePercent() + "%): the bands do not rank risk"));
            }
        }
        for (ScoringModel.Characteristic ch : config.characteristics()) {
            if (PROTECTED.matcher(ch.code()).find()) findings.add(new Finding("HIGH", "Characteristic " + ch.code() + " is a protected attribute"));
            if (ch.reasonCode() == null || !ScoringModel.REASONS.containsKey(ch.reasonCode())) {
                findings.add(new Finding("MEDIUM", "Characteristic " + ch.code() + " has no plain-language reason for the customer (BP-63)"));
            }
        }
        return new Backtest(v.getScorecardVersion(), from, today, rows.size(), observed.size(), defaults, auc, ModelMath.gini(auc), liveAuc, ModelMath.gini(liveAuc),
                dev.size(), recent.size(), psi, ModelMath.shares(ModelMath.bandCounts(rows.stream().map(ScorecardBacktest.Row::band).toList())), byBand, fairness,
                changed, findings);
    }

    /** Performance, stability and fairness against the model's thresholds; a sample too small to judge is a finding, not a pass. */
    private static List<Finding> judge(GovernedModel m, BigDecimal gini, int outcomes, int defaults, BigDecimal psi, BigDecimal fairness, String worst) {
        List<Finding> f = new ArrayList<>();
        if (gini == null || outcomes < m.getMinSample() || defaults < MIN_DEFAULTS) {
            f.add(new Finding("MEDIUM", "Back-test has " + outcomes + " loans with outcomes and " + defaults + " default(s): too few to judge discrimination"
                    + (gini == null ? "" : " (Gini " + gini + ")") + "; watch performance monitoring closely"));
        } else if (gini.compareTo(m.getGiniFloor()) < 0) {
            f.add(new Finding("HIGH", "Gini " + gini + " is below the floor of " + m.getGiniFloor()));
        }
        if (psi != null && psi.compareTo(m.getPsiBreach()) > 0) f.add(new Finding("HIGH", "Population unstable: PSI " + psi + " above " + m.getPsiBreach()));
        else if (psi != null && psi.compareTo(m.getPsiWarn()) > 0) f.add(new Finding("MEDIUM", "Population shifting: PSI " + psi + " above " + m.getPsiWarn()));
        if (fairness == null) {
            f.add(new Finding("MEDIUM", "Too few cases per gender, age band or region (at least " + MIN_GROUP + " each) to test fairness"));
        } else if (fairness.compareTo(m.getFairnessFloor()) < 0) {
            f.add(new Finding("HIGH", "Approval rates differ by group: ratio " + fairness + " below " + m.getFairnessFloor() + (worst == null ? "" : " (" + worst + ")")));
        }
        return f;
    }

    private static BigDecimal minRatio(Map<String, Map<String, BigDecimal>> rates) {
        BigDecimal min = null;
        for (Map<String, BigDecimal> groups : rates.values()) {
            List<BigDecimal> r = groups.values().stream().filter(Objects::nonNull).toList();
            if (r.size() < 2) continue;
            BigDecimal hi = Collections.max(r), lo = Collections.min(r);
            BigDecimal ratio = hi.signum() == 0 ? BigDecimal.ONE : lo.divide(hi, 4, RoundingMode.HALF_UP);
            if (min == null || ratio.compareTo(min) < 0) min = ratio;
        }
        return min;
    }

    // ---------------------------------------------------------------- helpers

    private ScoringModel.Config config(GovernedModel m, ModelVersion v) {
        if (v.getScorecardVersion() == null) throw new AfriException("Version " + v.getVersion() + " is not a scorecard", ResponseEnum.VALIDATION_ERROR);
        if (v.getScorecardVersion() == 0) return ScoringModel.defaults();
        return scorecardRepository.findByTenantIdAndVersion(m.getTenantId(), v.getScorecardVersion())
                .map(s -> JSON.readValue(s.getConfig(), ScoringModel.Config.class)).orElseThrow();
    }

    private static Map<String, BigDecimal> toDecimals(Map<String, ?> m) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, v == null ? BigDecimal.ZERO : new BigDecimal(v.toString())));
        return out;
    }

    private ModelView view(GovernedModel m) {
        List<VersionView> versions = versionRepository.findByModelIdOrderByVersionDesc(m.getId()).stream().map(this::versionView).toList();
        Integer champion = versions.stream().map(VersionView::version).filter(v -> v.getStatus() == ModelVersion.Status.CHAMPION).map(ModelVersion::getVersion)
                .findFirst().orElse(null);
        List<Integer> shadows = versions.stream().map(VersionView::version).filter(v -> v.getStatus() == ModelVersion.Status.SHADOW
                || v.getStatus() == ModelVersion.Status.CHALLENGER).map(ModelVersion::getVersion).toList();
        String scoring = m.getType() != GovernedModel.Type.CREDIT_SCORECARD ? null : m.getStatus() == GovernedModel.Status.RETIRED
                ? "withdrawn: rule-based scoring" : !m.isGoverning() ? "not yet governing: the scorecard approved before registration still scores until a version is champion"
                : m.isRuleBased() ? "rule-based scoring: no approved version, every application goes to a person" : "version " + champion + " scores";
        long open = taskRepository.findByTenantIdAndClosedAtIsNullOrderByDueOn(m.getTenantId()).stream().filter(t -> t.getModelId().equals(m.getId())).count();
        return new ModelView(m, versions, champion, shadows, scoring, open);
    }

    private VersionView versionView(ModelVersion v) {
        return new VersionView(v, v.getValidationReportId() == null ? null : reportRepository.findById(v.getValidationReportId()).orElse(null), lastMetric(v));
    }

    private ModelMetric lastMetric(ModelVersion v) {
        return metricRepository.findByModelIdAndMetricDateBetweenOrderByMetricDateDesc(v.getModelId(), LocalDate.now().minusDays(400), LocalDate.now().plusDays(1))
                .stream().filter(x -> x.getVersionId().equals(v.getId())).findFirst().orElse(null);
    }

    private GovernedModel model(UUID id, AuthContext ctx) {
        return modelRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Model not found", ResponseEnum.NOT_FOUND));
    }

    private static GovernedModel active(GovernedModel m) {
        if (m.getStatus() != GovernedModel.Status.ACTIVE) throw new AfriException("Model " + m.getCode() + " is retired", ResponseEnum.VALIDATION_ERROR);
        return m;
    }

    private ModelVersion version(GovernedModel m, int version) {
        return versionRepository.findByModelIdAndVersion(m.getId(), version)
                .orElseThrow(() -> new AfriException("Model " + m.getCode() + " has no version " + version, ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
