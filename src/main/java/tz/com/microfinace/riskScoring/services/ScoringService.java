package tz.com.microfinace.riskScoring.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.loans.services.ApplicationScoring;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.riskScoring.entities.Assessment;
import tz.com.microfinace.riskScoring.entities.HumanReview;
import tz.com.microfinace.riskScoring.entities.Scorecard;
import tz.com.microfinace.riskScoring.repositories.AssessmentRepository;
import tz.com.microfinace.riskScoring.repositories.HumanReviewRepository;
import tz.com.microfinace.riskScoring.repositories.ScorecardRepository;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Credit scoring and underwriting (BP-18, BP-63, FR-LON-06/07, FR-CMP-07). Every assessment stores the scorecard
 * version, its inputs and the reason codes; edge cases go to a person by rule; an automated decline tells the
 * customer the main reasons in their language and that a person can review it; human decisions against the system
 * need a reason and are counted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScoringService implements ApplicationScoring {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final ScorecardRepository scorecardRepository;
    private final AssessmentRepository assessmentRepository;
    private final HumanReviewRepository reviewRepository;
    private final CustomerRiskDirectory riskDirectory;
    private final CustomerService customerService;
    private final Notifier notifier;
    private final ApplicationEventPublisher eventPublisher;
    @PersistenceContext
    private EntityManager entityManager;
    @Autowired(required = false)
    private ScorecardGovernance governance;

    public void setGovernance(ScorecardGovernance governance) {
        this.governance = governance;
    }

    public record AssessmentView(Assessment assessment, List<ScoringModel.Points> points, List<ScoringModel.Reason> reasons, Map<String, Object> inputs) {
    }

    public record Explanation(String applicationNo, String language, String decision, List<String> reasons, String rightToReview) {
    }

    public record ReviewRequest(String channel, String customerStatement) {
    }

    public record ReviewDecision(boolean override, String reason) {
    }

    public record ScorecardDraft(ScoringModel.Config config, String reason) {
    }

    public record ScorecardView(int version, Scorecard.Status status, ScoringModel.Config config, UUID createdBy, UUID approvedBy, LocalDateTime approvedAt,
                                String changeReason) {
    }

    public record BandRow(String band, int assessed, int approved, int declined, int loans, int defaulted, BigDecimal defaultRatePercent) {
    }

    public record Metrics(LocalDate from, LocalDate to, int assessed, Map<String, Integer> decisions, int humanDecided, int overrides,
                          BigDecimal overrideRatePercent, BigDecimal approvalRatePercent, int reviewRequests, int reviewOverrides, List<BandRow> bands) {
    }

    // ---------------------------------------------------------------- scoring (BP-18 steps 2-7)

    @Override
    @Transactional
    public Outcome assess(Input in, UUID actorId) {
        // only a governed, approved version scores once the scorecard is under model governance (BP-62)
        ScorecardGovernance.Selection selection = governance == null ? null : governance.select(in.tenantId()).orElse(null);
        Scorecard card;
        ScoringModel.Config config;
        boolean ruleBased = selection != null && selection.champion() == null;
        if (selection == null) {
            card = scorecardRepository.findFirstByTenantIdAndStatusOrderByVersionDesc(in.tenantId(), Scorecard.Status.APPROVED).orElse(null);
            config = card == null ? ScoringModel.defaults() : JSON.readValue(card.getConfig(), ScoringModel.Config.class);
        } else if (ruleBased) {
            card = null;
            ScoringModel.Config d = ScoringModel.defaults();
            config = new ScoringModel.Config(d.basePoints(), d.characteristics(), d.cutoffs(), false, false, d.bShareOfMaxPercent(), d.nearCutoffPoints());
        } else {
            card = selection.champion() == 0 ? null : scorecardRepository.findByTenantIdAndVersion(in.tenantId(), selection.champion()).orElseThrow();
            config = card == null ? ScoringModel.defaults() : JSON.readValue(card.getConfig(), ScoringModel.Config.class);
        }
        CustomerRiskDirectory.CustomerRisk risk = riskDirectory.risk(in.tenantId(), in.customerId());
        boolean bureau = in.burden() != null && "BUREAU".equals(in.burden().source());

        Map<String, BigDecimal> values = new LinkedHashMap<>();
        values.put("LOAN_CYCLE", BigDecimal.valueOf(in.loanCycle()));
        values.put("REPAID_LOANS", BigDecimal.valueOf(in.repaidLoans()));
        values.put("WORST_DPD_HERE", in.worstDpdHere() == null ? null : BigDecimal.valueOf(in.worstDpdHere()));
        values.put("SAVINGS_TO_LOAN_PCT", percent(in.savingsBalance(), in.amount()));
        values.put("DEBT_SERVICE_PCT", in.burden() == null ? null : in.burden().debtServicePercent());
        values.put("OTHER_LENDERS", bureau && in.burden().lenders() != null ? BigDecimal.valueOf(in.burden().lenders() - 1L) : null);
        values.put("BUREAU_ARREARS_DAYS", bureau && in.burden().bureauWorstDpd() != null ? BigDecimal.valueOf(in.burden().bureauWorstDpd()) : null);
        values.put("COLLATERAL_COVERAGE_PCT", percent(in.collateralForcedSaleValue(), in.amount()));
        values.put("GUARANTORS", BigDecimal.valueOf(in.guarantorsAccepted()));
        values.put("KYC_RISK", risk.risk() == null ? null : BigDecimal.valueOf(risk.risk() == RiskLevel.LOW ? 0 : risk.risk() == RiskLevel.MEDIUM ? 1 : 2));
        ScoringModel.Score s = ScoringModel.score(config, values);

        BigDecimal own = in.burden() == null ? BigDecimal.ZERO : in.burden().ownMonthly(), other = in.burden() == null ? Optional.ofNullable(in.declaredOtherDebt())
                .orElse(BigDecimal.ZERO) : in.burden().otherMonthly();
        BigDecimal[] afford = ScoringModel.affordability(in.monthlyIncome(), in.monthlyExpenses(), own, other, in.maxInstalmentToIncomePercent(),
                in.maxDebtServicePercent(), in.rate(), in.tenure(), in.periodsPerYear());
        List<ScoringModel.Reason> reasons = new ArrayList<>(s.reasons());
        boolean aboveAffordable = afford[1] != null && in.amount().compareTo(afford[1]) > 0;
        if (aboveAffordable) reasons.add(0, ScoringModel.REASONS.get("ABOVE_AFFORDABLE"));

        // the decision (BP-18 step 7), with the edge cases that always go to a person (BP-63)
        ScoringModel.Cutoffs k = config.cutoffs();
        int margin = config.nearCutoffPoints();
        List<String> edge = new ArrayList<>();
        if (risk.potentialMatch() || risk.confirmedSanctioned() || risk.pep()) edge.add("screening match or PEP");
        if (in.loanCycle() <= 1 && !bureau && Optional.ofNullable(in.savingsBalance()).orElse(BigDecimal.ZERO).signum() <= 0) edge.add("thin file");
        if (bureau && in.monthlyIncome() != null && in.monthlyIncome().signum() > 0) {
            BigDecimal declared = Optional.ofNullable(in.declaredOtherDebt()).orElse(BigDecimal.ZERO);
            if (in.burden().otherMonthly().subtract(declared).multiply(HUNDRED).compareTo(in.monthlyIncome().multiply(BigDecimal.TEN)) >= 0) {
                edge.add("declared debts differ from the credit bureau");
            }
        }
        Decision decision;
        String rule;
        if (ruleBased) {
            decision = Decision.REVIEW;
            rule = "band " + s.band() + ": rule-based scoring (" + selection.note() + "), a person decides";
        } else if ("E".equals(s.band())) {
            if (!config.autoReject()) {
                decision = Decision.REVIEW;
                rule = "band E: a person decides (automatic decline is off)";
            } else if (!edge.isEmpty()) {
                decision = Decision.REVIEW;
                rule = "band E but " + String.join(", ", edge) + ": a person decides";
            } else if (k.d() - s.score() <= margin) {
                decision = Decision.REVIEW;
                rule = "band E within " + margin + " points of band D: a person decides";
            } else {
                decision = Decision.AUTO_REJECT;
                rule = "band E (below " + k.d() + "): declined automatically";
            }
        } else if (config.autoRecommend() && edge.isEmpty() && !aboveAffordable && ("A".equals(s.band()) && in.amount().compareTo(in.productMaxAmount()) <= 0
                && s.score() - k.a() > margin || "B".equals(s.band()) && s.score() - k.b() > margin
                && in.amount().compareTo(in.productMaxAmount().multiply(BigDecimal.valueOf(config.bShareOfMaxPercent()), MC).divide(HUNDRED, MC)) <= 0)) {
            decision = Decision.AUTO_APPROVE;
            rule = "band " + s.band() + ": recommended by the system";
        } else {
            decision = Decision.REVIEW;
            rule = "band " + s.band() + ": manual review" + (edge.isEmpty() ? "" : " (" + String.join(", ", edge) + ")");
        }

        Map<String, Object> inputs = new LinkedHashMap<>();
        values.forEach((key, v) -> inputs.put(key, v));
        inputs.put("amount", in.amount());
        inputs.put("monthlyIncome", in.monthlyIncome());
        inputs.put("monthlyExpenses", in.monthlyExpenses());
        inputs.put("declaredOtherDebt", in.declaredOtherDebt());
        inputs.put("ownMonthly", own);
        inputs.put("otherMonthly", other);
        inputs.put("newMonthly", in.monthlyInstalment());
        inputs.put("otherDebtSource", in.burden() == null ? null : in.burden().source());
        inputs.put("bureauEnquiryId", in.burden() == null ? null : in.burden().enquiryId());
        inputs.put("kycRisk", risk.risk() == null ? null : risk.risk().name());
        inputs.put("pep", risk.pep());

        Assessment a = new Assessment();
        a.setTenantId(in.tenantId());
        a.setApplicationId(in.applicationId());
        a.setApplicationNo(in.applicationNo());
        a.setCustomerId(in.customerId());
        a.setScorecardVersion(ruleBased ? -1 : card == null ? 0 : card.getVersion()); // -1: rule-based, no model version
        a.setInputs(JSON.writeValueAsString(inputs));
        a.setScore(s.score());
        a.setBand(s.band());
        a.setDti(in.burden() == null ? null : in.burden().debtServicePercent());
        a.setAffordabilityMaxInstalment(afford[0]);
        a.setAffordabilityMax(afford[1]);
        a.setCoverageRatio(percent(in.collateralForcedSaleValue(), in.amount()));
        a.setReasonCodes(JSON.writeValueAsString(Map.of("points", s.points(), "reasons", reasons)));
        a.setDecision(decision);
        a.setDecisionRule(rule);
        a.setCreatedBy(actorId);
        if (selection != null && !selection.shadows().isEmpty()) a.setShadowScores(JSON.writeValueAsString(shadowScores(in.tenantId(), selection.shadows(), values)));
        assessmentRepository.save(a);
        log.info("LOAN_SCORED {}: score {} band {} -> {} ({}) with scorecard v{}", in.applicationNo(), s.score(), s.band(), decision, rule, a.getScorecardVersion());
        if (decision == Decision.AUTO_REJECT) adverseNotice(a, reasons);
        return new Outcome(a.getId(), s.score(), s.band(), decision, rule, reasons.stream().map(ScoringModel.Reason::en).toList(), afford[1]);
    }

    @Override
    @Transactional
    public void humanDecision(UUID tenantId, UUID applicationId, boolean approved, String reason, UUID actorId) {
        Assessment a = assessmentRepository.findFirstByTenantIdAndApplicationIdOrderByCreatedAtDesc(tenantId, applicationId).orElse(null);
        if (a == null) return; // scored before scoring existed
        boolean override = approved ? "E".equals(a.getBand()) || a.getDecision() == Decision.AUTO_REJECT : a.getDecision() == Decision.AUTO_APPROVE;
        if (override && (reason == null || reason.isBlank())) {
            throw new AfriException("This goes against the system's decision (band " + a.getBand() + ", " + a.getDecisionRule() + "); give the reason",
                    ResponseEnum.VALIDATION_ERROR);
        }
        a.setHumanDecision(approved ? "APPROVED" : "REJECTED");
        a.setOverridden(override);
        a.setOverrideReason(override ? reason.trim() : null);
        a.setDecidedBy(actorId);
        assessmentRepository.save(a);
        if (override) log.warn("Scoring override on {}: band {} {} -> {} by {}: {}", a.getApplicationNo(), a.getBand(), a.getDecision(), a.getHumanDecision(), actorId, reason);
    }

    // ---------------------------------------------------------------- views and explanations (BP-63)

    @Transactional(readOnly = true)
    public AssessmentView latest(UUID applicationId, AuthContext ctx) {
        return view(assessmentRepository.findFirstByTenantIdAndApplicationIdOrderByCreatedAtDesc(requireTenant(ctx), applicationId)
                .orElseThrow(() -> new AfriException("The application has not been scored", ResponseEnum.NOT_FOUND)));
    }

    @Transactional(readOnly = true)
    public List<Assessment> history(UUID applicationId, AuthContext ctx) {
        return assessmentRepository.findByTenantIdAndApplicationIdOrderByCreatedAtDesc(requireTenant(ctx), applicationId);
    }

    /** The plain-language reasons in the customer's language (or the one asked for), as the notice gives them. */
    @Transactional(readOnly = true)
    public Explanation explain(UUID assessmentId, String language, AuthContext ctx) {
        Assessment a = find(assessmentId, ctx);
        String lang = language != null ? language : "sw".equals(customerService.getContact(a.getTenantId(), a.getCustomerId()).preferredLanguage()) ? "sw" : "en";
        boolean sw = "sw".equals(lang);
        List<String> reasons = reasons(a).stream().map(r -> sw ? r.sw() : r.en()).toList();
        String decision = switch (a.getDecision()) {
            case AUTO_REJECT -> sw ? "Ombi limekataliwa na mfumo" : "Declined by the system";
            case AUTO_APPROVE -> sw ? "Limependekezwa na mfumo; afisa ataamua" : "Recommended by the system; an officer decides";
            case REVIEW -> sw ? "Afisa wa mikopo atapitia ombi" : "A credit officer will review the application";
        };
        return new Explanation(a.getApplicationNo(), lang, decision, reasons, sw ? "Una haki ya kuomba mtu apitie uamuzi wowote wa mfumo."
                : "You have the right to ask a person to review any automated decision.");
    }

    // ---------------------------------------------------------------- human review of automated declines (BP-63, BP-49)

    @Transactional
    public HumanReview requestReview(UUID assessmentId, ReviewRequest r, AuthContext ctx) {
        Assessment a = find(assessmentId, ctx);
        if (a.getDecision() != Decision.AUTO_REJECT) throw new AfriException("Only an automated decline is reviewed this way", ResponseEnum.VALIDATION_ERROR);
        if (reviewRepository.existsByAssessmentIdAndStatus(a.getId(), HumanReview.Status.OPEN)) {
            throw new AfriException("A review of this decision is already open", ResponseEnum.VALIDATION_ERROR);
        }
        HumanReview h = new HumanReview();
        h.setTenantId(a.getTenantId());
        h.setAssessmentId(a.getId());
        h.setApplicationId(a.getApplicationId());
        h.setChannel(r == null || r.channel() == null || r.channel().isBlank() ? "BRANCH" : r.channel().trim().toUpperCase(Locale.ROOT));
        h.setCustomerStatement(r == null || r.customerStatement() == null || r.customerStatement().isBlank() ? null : r.customerStatement().trim());
        h.setCreatedBy(ctx.userId());
        return reviewRepository.save(h);
    }

    @Transactional(readOnly = true)
    public List<HumanReview> openReviews(AuthContext ctx) {
        return reviewRepository.findByTenantIdAndStatusOrderByCreatedAt(requireTenant(ctx), HumanReview.Status.OPEN);
    }

    /** By someone other than who took the request: the decline confirmed, or overridden (back to normal review). */
    @Transactional
    public HumanReview decideReview(UUID reviewId, ReviewDecision r, AuthContext ctx) {
        HumanReview h = reviewRepository.findByIdAndTenantId(reviewId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Review not found", ResponseEnum.NOT_FOUND));
        if (h.getStatus() != HumanReview.Status.OPEN) throw new AfriException("The review is already " + h.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(h.getCreatedBy(), ctx.userId());
        if (r == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the reason for the outcome", ResponseEnum.VALIDATION_ERROR);
        h.setStatus(r.override() ? HumanReview.Status.OVERRIDDEN : HumanReview.Status.CONFIRMED);
        h.setReviewedBy(ctx.userId());
        h.setReviewedAt(LocalDateTime.now());
        h.setOutcomeReason(r.reason().trim());
        reviewRepository.save(h);
        if (r.override()) {
            Assessment a = assessmentRepository.findById(h.getAssessmentId()).orElseThrow();
            a.setOverridden(true);
            a.setOverrideReason("review: " + r.reason().trim());
            a.setDecidedBy(ctx.userId());
            assessmentRepository.save(a);
            eventPublisher.publishEvent(new tz.com.microfinace.loans.services.ScoringReviewOverridden(h.getTenantId(), h.getApplicationId(), r.reason().trim(), ctx.userId()));
        }
        return h;
    }

    // ---------------------------------------------------------------- scorecard versions (BP-18 controls)

    @Transactional(readOnly = true)
    public List<ScorecardView> scorecards(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<ScorecardView> out = new ArrayList<>(scorecardRepository.findByTenantIdOrderByVersionDesc(tenantId).stream().map(this::view).toList());
        if (scorecardRepository.findFirstByTenantIdAndStatusOrderByVersionDesc(tenantId, Scorecard.Status.APPROVED).isEmpty()) {
            out.add(new ScorecardView(0, Scorecard.Status.APPROVED, ScoringModel.defaults(), null, null, null, "built-in default"));
        }
        return out;
    }

    @Transactional
    public ScorecardView draft(ScorecardDraft r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.config() == null) throw new AfriException("Give the scorecard", ResponseEnum.VALIDATION_ERROR);
        if (r.reason() == null || r.reason().isBlank()) throw new AfriException("Say why the scorecard changes", ResponseEnum.VALIDATION_ERROR);
        validate(r.config());
        Scorecard s = new Scorecard();
        s.setTenantId(tenantId);
        s.setVersion(scorecardRepository.findFirstByTenantIdOrderByVersionDesc(tenantId).map(x -> x.getVersion() + 1).orElse(1));
        s.setConfig(JSON.writeValueAsString(r.config()));
        s.setChangeReason(r.reason().trim());
        s.setCreatedBy(ctx.userId());
        return view(scorecardRepository.save(s));
    }

    @Transactional
    public ScorecardView approve(int version, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Scorecard s = scorecardRepository.findByTenantIdAndVersion(tenantId, version).filter(x -> x.getStatus() == Scorecard.Status.DRAFT)
                .orElseThrow(() -> new AfriException("No draft scorecard version " + version, ResponseEnum.NOT_FOUND));
        if (governance != null && governance.registered(tenantId)) {
            throw new AfriException("The scorecard is under model governance (BP-62): register version " + version + " in the model registry, have it validated, "
                    + "approved by the model risk committee and deployed", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(s.getCreatedBy(), ctx.userId());
        scorecardRepository.findFirstByTenantIdAndStatusOrderByVersionDesc(tenantId, Scorecard.Status.APPROVED).ifPresent(old -> {
            old.setStatus(Scorecard.Status.RETIRED);
            scorecardRepository.save(old);
        });
        s.setStatus(Scorecard.Status.APPROVED);
        s.setApprovedBy(ctx.userId());
        s.setApprovedAt(LocalDateTime.now());
        log.info("Scorecard v{} of tenant {} approved by {}", version, tenantId, ctx.userId());
        return view(scorecardRepository.save(s));
    }

    @Transactional
    public ScorecardView rejectDraft(int version, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Scorecard s = scorecardRepository.findByTenantIdAndVersion(tenantId, version).filter(x -> x.getStatus() == Scorecard.Status.DRAFT)
                .orElseThrow(() -> new AfriException("No draft scorecard version " + version, ResponseEnum.NOT_FOUND));
        s.setStatus(Scorecard.Status.REJECTED);
        return view(scorecardRepository.save(s));
    }

    // ---------------------------------------------------------------- KPIs (BP-18)

    /** Approval and override rates, decisions, and default rate by band (score validation: DPD above 30 counts as default). */
    @Transactional(readOnly = true)
    public Metrics metrics(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to, start = from == null ? end.minusMonths(12) : from;
        // the latest assessment of each application
        Map<UUID, Assessment> latest = new LinkedHashMap<>();
        assessmentRepository.findByTenantIdAndCreatedAtBetween(tenantId, start.atStartOfDay(), end.plusDays(1).atStartOfDay()).stream()
                .sorted(Comparator.comparing(Assessment::getCreatedAt)).forEach(a -> latest.put(a.getApplicationId(), a));
        Map<String, Integer> decisions = new TreeMap<>();
        latest.values().forEach(a -> decisions.merge(a.getDecision().name(), 1, Integer::sum));
        int decided = (int) latest.values().stream().filter(a -> a.getHumanDecision() != null).count();
        int overrides = (int) latest.values().stream().filter(Assessment::isOverridden).count();
        int approved = (int) latest.values().stream().filter(a -> "APPROVED".equals(a.getHumanDecision())).count();
        int declined = (int) latest.values().stream().filter(a -> "REJECTED".equals(a.getHumanDecision()) || a.getDecision() == Decision.AUTO_REJECT
                && !a.isOverridden()).count();
        Map<UUID, Integer> dpd = new HashMap<>();
        if (!latest.isEmpty()) {
            entityManager.createQuery("select l.applicationId, l.dpd from Loan l where l.tenantId = :t and l.applicationId in :ids", Object[].class)
                    .setParameter("t", tenantId).setParameter("ids", latest.keySet()).getResultList()
                    .forEach(row -> dpd.put((UUID) row[0], (Integer) row[1]));
        }
        List<BandRow> bands = new ArrayList<>();
        for (String band : List.of("A", "B", "C", "D", "E")) {
            List<Assessment> in = latest.values().stream().filter(a -> band.equals(a.getBand())).toList();
            int loans = (int) in.stream().filter(a -> dpd.containsKey(a.getApplicationId())).count();
            int defaulted = (int) in.stream().filter(a -> dpd.getOrDefault(a.getApplicationId(), 0) > 30).count();
            bands.add(new BandRow(band, in.size(), (int) in.stream().filter(a -> "APPROVED".equals(a.getHumanDecision())).count(),
                    (int) in.stream().filter(a -> "REJECTED".equals(a.getHumanDecision()) || a.getDecision() == Decision.AUTO_REJECT && !a.isOverridden()).count(),
                    loans, defaulted, pct(defaulted, loans)));
        }
        long reviewRequests = entityManager.createQuery("select count(h) from HumanReview h where h.tenantId = :t and h.createdAt >= :s", Long.class)
                .setParameter("t", tenantId).setParameter("s", start.atStartOfDay()).getSingleResult();
        long reviewOverrides = entityManager.createQuery("select count(h) from HumanReview h where h.tenantId = :t and h.createdAt >= :s and h.status = "
                + "tz.com.microfinace.riskScoring.entities.HumanReview.Status.OVERRIDDEN", Long.class).setParameter("t", tenantId).setParameter("s", start.atStartOfDay())
                .getSingleResult();
        return new Metrics(start, end, latest.size(), decisions, decided, overrides, pct(overrides, Math.max(decided, overrides)), pct(approved, approved + declined),
                (int) reviewRequests, (int) reviewOverrides, bands);
    }

    // ---------------------------------------------------------------- helpers

    /** The shadow and challenger versions' score and band on the same inputs: recorded, never deciding (BP-62 step 5). */
    private Map<String, Object> shadowScores(UUID tenantId, List<Integer> versions, Map<String, BigDecimal> values) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Integer v : versions) {
            ScoringModel.Config c = v == 0 ? ScoringModel.defaults() : scorecardRepository.findByTenantIdAndVersion(tenantId, v)
                    .map(x -> JSON.readValue(x.getConfig(), ScoringModel.Config.class)).orElse(null);
            if (c == null) continue;
            ScoringModel.Score sc = ScoringModel.score(c, values);
            out.put("v" + v, Map.of("score", sc.score(), "band", sc.band()));
        }
        return out;
    }

    private void adverseNotice(Assessment a, List<ScoringModel.Reason> reasons) {
        CustomerContactView c = customerService.getContact(a.getTenantId(), a.getCustomerId());
        boolean sw = "sw".equals(c.preferredLanguage());
        String text = String.join("; ", reasons.stream().limit(3).map(r -> sw ? r.sw() : r.en()).toList());
        notifier.notify(a.getTenantId(), a.getCustomerId(), NotificationEvent.LOAN_DECLINED, "DECLINED:" + a.getId(),
                Map.of("applicationNo", a.getApplicationNo(), "reasons", text.isEmpty() ? (sw ? "alama ya mkopo iko chini" : "the credit score is low") : text));
    }

    private AssessmentView view(Assessment a) {
        Map<String, Object> codes = JSON.readValue(a.getReasonCodes(), Map.class);
        List<ScoringModel.Points> points = JSON.convertValue(codes.get("points"), JSON.getTypeFactory().constructCollectionType(List.class, ScoringModel.Points.class));
        return new AssessmentView(a, points, reasons(a), JSON.readValue(a.getInputs(), Map.class));
    }

    private List<ScoringModel.Reason> reasons(Assessment a) {
        Map<String, Object> codes = JSON.readValue(a.getReasonCodes(), Map.class);
        return JSON.convertValue(codes.get("reasons"), JSON.getTypeFactory().constructCollectionType(List.class, ScoringModel.Reason.class));
    }

    private ScorecardView view(Scorecard s) {
        return new ScorecardView(s.getVersion(), s.getStatus(), JSON.readValue(s.getConfig(), ScoringModel.Config.class), s.getCreatedBy(), s.getApprovedBy(),
                s.getApprovedAt(), s.getChangeReason());
    }

    private static void validate(ScoringModel.Config c) {
        if (c.characteristics() == null || c.characteristics().isEmpty()) throw new AfriException("A scorecard needs characteristics", ResponseEnum.VALIDATION_ERROR);
        for (ScoringModel.Characteristic ch : c.characteristics()) {
            if (ch.code() == null || ch.bins() == null || ch.bins().isEmpty()) {
                throw new AfriException("Characteristic " + ch.code() + " needs bins", ResponseEnum.VALIDATION_ERROR);
            }
        }
        ScoringModel.Cutoffs k = c.cutoffs();
        if (k == null || !(k.a() > k.b() && k.b() > k.c() && k.c() > k.d())) {
            throw new AfriException("Band cut-offs must fall from A to D", ResponseEnum.VALIDATION_ERROR);
        }
        if (c.bShareOfMaxPercent() < 0 || c.bShareOfMaxPercent() > 100 || c.nearCutoffPoints() < 0) {
            throw new AfriException("Band B share 0-100% and a non-negative near-cut-off margin", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private Assessment find(UUID id, AuthContext ctx) {
        return assessmentRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Assessment not found", ResponseEnum.NOT_FOUND));
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        if (part == null || whole == null || whole.signum() == 0) return BigDecimal.ZERO;
        return part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal pct(int part, int whole) {
        return whole == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(part * 100.0 / whole).setScale(2, RoundingMode.HALF_UP);
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
