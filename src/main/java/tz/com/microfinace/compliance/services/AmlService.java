package tz.com.microfinace.compliance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.compliance.dto.AmlDtos.*;
import tz.com.microfinace.compliance.entities.*;
import tz.com.microfinace.compliance.repositories.*;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * AML alerts, held payments, cases and STRs (BP-38 steps 2-7, BP-61 steps 5-6, FR-CMP-02). Every case view is written
 * to the audit trail; nothing here reaches the customer (no tipping-off).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AmlService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final EnumSet<CaseStatus> NOT_CLOSED = EnumSet.of(CaseStatus.OPEN, CaseStatus.CLOSURE_PROPOSED);

    private final AmlSettingsRepository settingsRepository;
    private final AmlEventRepository eventRepository;
    private final AmlAlertRepository alertRepository;
    private final AmlCaseRepository caseRepository;
    private final StrReportRepository strRepository;
    private final MonitoredCustomerRepository monitoredRepository;
    private final CustomerRiskDirectory riskDirectory;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditWriter auditWriter;

    // ---------------------------------------------------------------- scenario settings (BR-38), maker-checker

    @Transactional(readOnly = true)
    public SettingsView settings(AuthContext ctx) {
        AmlSettings s = settingsRepository.findByTenantId(requireTenant(ctx)).orElseGet(AmlSettings::new);
        Settings pending = s.getPendingChange() == null ? null : JSON.readValue(s.getPendingChange(), Settings.class);
        return new SettingsView(s.getRuleVersion(), Settings.of(s), pending, s.getPendingBy(), s.getPendingAt());
    }

    /** A rule change waits for a second person (BP-61: rules are changed under control). */
    @Transactional
    public SettingsView proposeSettings(Settings r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        validate(r);
        AmlSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> fresh(tenantId, ctx));
        s.setPendingChange(JSON.writeValueAsString(r));
        s.setPendingBy(ctx.userId());
        s.setPendingAt(LocalDateTime.now());
        settingsRepository.save(s);
        return settings(ctx);
    }

    @Transactional
    public SettingsView approveSettings(AuthContext ctx) {
        AmlSettings s = settingsRepository.findByTenantId(requireTenant(ctx)).filter(x -> x.getPendingChange() != null)
                .orElseThrow(() -> new AfriException("No AML rule change is waiting for approval", ResponseEnum.VALIDATION_ERROR));
        AccessChangeRequest.requireDifferent(s.getPendingBy(), ctx.userId());
        Settings r = JSON.readValue(s.getPendingChange(), Settings.class);
        s.setCashThreshold(r.cashThreshold());
        s.setStructuringFloorPercent(r.structuringFloorPercent());
        s.setStructuringCount(r.structuringCount());
        s.setVelocityCount(r.velocityCount());
        s.setRapidMinimum(r.rapidMinimum());
        s.setDormantDays(r.dormantDays());
        s.setDormantMinimum(r.dormantMinimum());
        s.setAlertScore(r.alertScore());
        s.setHoldScore(r.holdScore());
        s.setBlockScore(r.blockScore());
        s.setHoldSlaMinutes(r.holdSlaMinutes());
        s.setFiuEntityId(blank(r.fiuEntityId()) ? null : r.fiuEntityId().trim());
        s.setRuleVersion(s.getRuleVersion() + 1);
        s.setPendingChange(null);
        s.setPendingBy(null);
        s.setPendingAt(null);
        s.setUpdatedBy(ctx.userId());
        settingsRepository.save(s);
        log.info("AML rules of tenant {} are now version {} (approved by {})", s.getTenantId(), s.getRuleVersion(), ctx.userId());
        return settings(ctx);
    }

    // ---------------------------------------------------------------- alerts (BP-38 step 3, BP-61 step 5)

    @Transactional(readOnly = true)
    public Page<AmlAlert> alerts(AlertStatus status, HoldState hold, Pageable pageable, AuthContext ctx) {
        return alertRepository.queue(requireTenant(ctx), status, hold, pageable);
    }

    @Transactional
    public AlertView alert(UUID alertId, AuthContext ctx) {
        AmlAlert a = findAlert(alertId, ctx);
        viewed(a.getTenantId(), "AmlAlert", a.getId());
        return view(a);
    }

    @Transactional
    public AlertView decide(UUID alertId, DecisionRequest r, AuthContext ctx) {
        AmlAlert a = findAlert(alertId, ctx);
        if (r == null || r.action() == null) throw new AfriException("Give the action: CLEAR, ESCALATE, RELEASE or BLOCK", ResponseEnum.VALIDATION_ERROR);
        if (blank(r.reason())) throw new AfriException("Give the reason for the decision", ResponseEnum.VALIDATION_ERROR);
        switch (r.action()) {
            case CLEAR -> {
                requireOpen(a);
                a.setStatus(AlertStatus.CLEARED);
                if (a.getHoldState() == HoldState.HELD) settleHold(a, true, ctx);
            }
            case ESCALATE -> {
                requireOpen(a);
                escalate(a, ctx);
            }
            case RELEASE -> {
                requireHeld(a);
                if (a.getStatus() == AlertStatus.OPEN) a.setStatus(AlertStatus.CLEARED);
                settleHold(a, true, ctx);
            }
            case BLOCK -> {
                requireHeld(a);
                settleHold(a, false, ctx);
                if (a.getStatus() == AlertStatus.OPEN) escalate(a, ctx); // a refused payment is investigated
            }
        }
        a.setDecidedBy(ctx.userId());
        a.setDecidedAt(LocalDateTime.now());
        a.setDecisionReason(r.reason().trim());
        alertRepository.save(a);
        log.info("AML alert {} {} by {}: {}", a.getAlertNo(), r.action(), ctx.userId(), r.reason());
        return view(a);
    }

    // ---------------------------------------------------------------- cases (BP-38 steps 4-7)

    @Transactional(readOnly = true)
    public Page<AmlCase> cases(boolean closed, Pageable pageable, AuthContext ctx) {
        return caseRepository.findByTenantIdAndStatusInOrderByCreatedAtDesc(requireTenant(ctx),
                closed ? EnumSet.of(CaseStatus.CLOSED) : NOT_CLOSED, pageable);
    }

    @Transactional
    public CaseView amlCase(UUID caseId, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        viewed(c.getTenantId(), "AmlCase", c.getId());
        return caseView(c);
    }

    @Transactional
    public CaseView addNote(UUID caseId, NoteRequest r, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        if (c.getStatus() == CaseStatus.CLOSED) throw new AfriException("The case is closed", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.note())) throw new AfriException("Write the note", ResponseEnum.VALIDATION_ERROR);
        String entry = LocalDateTime.now().withNano(0) + " " + ctx.userId() + ": " + r.note().trim();
        String all = c.getFindings() == null ? entry : c.getFindings() + "\n" + entry;
        if (all.length() > 8000) throw new AfriException("The case notes are full; summarise them in the closure reason", ResponseEnum.VALIDATION_ERROR);
        c.setFindings(all);
        caseRepository.save(c);
        return caseView(c);
    }

    /** The first of the four eyes: the outcome and why. Held payments must be decided first. */
    @Transactional
    public CaseView proposeClosure(UUID caseId, ClosureRequest r, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        if (c.getStatus() != CaseStatus.OPEN) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.outcome() == null || blank(r.reason())) throw new AfriException("Give the outcome and the reason", ResponseEnum.VALIDATION_ERROR);
        if (alertRepository.findByCaseIdOrderByCreatedAt(c.getId()).stream().anyMatch(a -> a.getHoldState() == HoldState.HELD)) {
            throw new AfriException("Release or block the held payments of the case first", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.outcome() == CaseOutcome.STR_FILED && strRepository.findByCaseIdOrderByCreatedAt(c.getId()).stream()
                .noneMatch(s -> s.getStatus() == StrStatus.SUBMITTED)) {
            throw new AfriException("Record the FIU's reference of the STR before closing as STR_FILED", ResponseEnum.VALIDATION_ERROR);
        }
        c.setOutcome(r.outcome());
        c.setClosureReason(r.reason().trim());
        c.setProposedBy(ctx.userId());
        c.setProposedAt(LocalDateTime.now());
        c.setStatus(CaseStatus.CLOSURE_PROPOSED);
        caseRepository.save(c);
        return caseView(c);
    }

    /** The second of the four eyes (the MLRO); the outcome is applied to the customer. */
    @Transactional
    public CaseView approveClosure(UUID caseId, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        if (c.getStatus() != CaseStatus.CLOSURE_PROPOSED) throw new AfriException("No closure is proposed", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getProposedBy(), ctx.userId());
        c.setStatus(CaseStatus.CLOSED);
        c.setClosedBy(ctx.userId());
        c.setClosedAt(LocalDateTime.now());
        caseRepository.save(c);
        switch (c.getOutcome()) {
            case ENHANCED_MONITORING -> {
                MonitoredCustomer m = new MonitoredCustomer();
                m.setTenantId(c.getTenantId());
                m.setCustomerId(c.getCustomerId());
                m.setCaseId(c.getId());
                m.setUntil(LocalDate.now().plusMonths(6));
                m.setCreatedBy(ctx.userId());
                monitoredRepository.save(m);
            }
            case STR_FILED, EXIT_RELATIONSHIP -> riskDirectory.raiseRisk(c.getTenantId(), c.getCustomerId(), "AML case " + c.getCaseNo() + ": " + c.getOutcome());
            case NO_SUSPICION -> { }
        }
        log.info("AML case {} closed as {} ({} proposed, {} approved)", c.getCaseNo(), c.getOutcome(), c.getProposedBy(), ctx.userId());
        return caseView(c);
    }

    @Transactional
    public CaseView rejectClosure(UUID caseId, NoteRequest r, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        if (c.getStatus() != CaseStatus.CLOSURE_PROPOSED) throw new AfriException("No closure is proposed", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getProposedBy(), ctx.userId());
        if (r == null || blank(r.note())) throw new AfriException("Say why the case stays open", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(CaseStatus.OPEN);
        c.setOutcome(null);
        c.setProposedBy(null);
        c.setProposedAt(null);
        caseRepository.save(c);
        return addNote(caseId, new NoteRequest("Closure sent back: " + r.note().trim()), ctx);
    }

    // ---------------------------------------------------------------- STR (BP-38 steps 5-6, goAML)

    @Transactional
    public StrSummary generateStr(UUID caseId, StrRequest r, AuthContext ctx) {
        AmlCase c = findCase(caseId, ctx);
        if (c.getStatus() == CaseStatus.CLOSED) throw new AfriException("The case is closed", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.reason())) throw new AfriException("Give the grounds for suspicion", ResponseEnum.VALIDATION_ERROR);
        List<AmlAlert> alerts = alertRepository.findByCaseIdOrderByCreatedAt(c.getId());
        AmlSettings s = settingsRepository.findByTenantId(c.getTenantId()).orElseGet(AmlSettings::new);
        CustomerKycView customer = customerService.getForKyc(c.getTenantId(), c.getCustomerId());
        String base = tenantService.getSettings(c.getTenantId()).getBaseCurrency();
        StrReport report = new StrReport();
        report.setTenantId(c.getTenantId());
        report.setCaseId(c.getId());
        report.setReportNo(DocumentNumbers.next("STR", no -> strRepository.existsByTenantIdAndReportNo(c.getTenantId(), no)));
        report.setReason(r.reason().trim());
        report.setActionTaken(blank(r.actionTaken()) ? null : r.actionTaken().trim());
        report.setGoamlXml(GoAmlWriter.write(new GoAmlWriter.Report(s.getFiuEntityId(), report.getReportNo(), c.getCaseNo(), LocalDateTime.now().withNano(0),
                base, tenantService.getTenant(c.getTenantId()).getCountryCode(), report.getReason(), report.getActionTaken(), String.valueOf(ctx.userId()), customer, alerts)));
        report.setCreatedBy(ctx.userId());
        strRepository.save(report);
        c.setStrId(report.getId());
        caseRepository.save(c);
        if (s.getFiuEntityId() == null) log.warn("STR {} has no FIU entity id: set fiuEntityId in the AML settings before filing", report.getReportNo());
        return StrSummary.of(report);
    }

    @Transactional
    public String strXml(UUID strId, AuthContext ctx) {
        StrReport r = findStr(strId, ctx);
        viewed(r.getTenantId(), "StrReport", r.getId());
        return r.getGoamlXml();
    }

    /** The MLRO files the STR on the FIU portal and records the reference; someone other than its author. */
    @Transactional
    public StrSummary submitted(UUID strId, SubmittedRequest req, AuthContext ctx) {
        StrReport r = findStr(strId, ctx);
        if (r.getStatus() == StrStatus.SUBMITTED) throw new AfriException("The STR is already recorded as filed", ResponseEnum.VALIDATION_ERROR);
        if (req == null || blank(req.fiuReference())) throw new AfriException("Give the FIU's reference", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(r.getCreatedBy(), ctx.userId());
        r.setStatus(StrStatus.SUBMITTED);
        r.setFiuReference(req.fiuReference().trim());
        r.setSubmittedBy(ctx.userId());
        r.setSubmittedAt(LocalDateTime.now());
        strRepository.save(r);
        log.warn("STR_FILED: {} for case {} (FIU reference {})", r.getReportNo(), r.getCaseId(), r.getFiuReference());
        return StrSummary.of(r);
    }

    // ---------------------------------------------------------------- KPIs (BP-61)

    @Transactional(readOnly = true)
    public Kpis kpis(int days, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        int d = days <= 0 ? 30 : Math.min(days, 366);
        LocalDateTime since = LocalDateTime.now().minusDays(d);
        long transactions = eventRepository.countByTenantIdAndOccurredAtAfter(tenantId, since);
        List<AmlAlert> alerts = alertRepository.findByTenantIdAndCreatedAtAfter(tenantId, since);
        long decided = alerts.stream().filter(a -> a.getStatus() != AlertStatus.OPEN).count();
        long falsePositives = alerts.stream().filter(a -> a.getStatus() == AlertStatus.CLEARED).count();
        long heldOpen = alerts.stream().filter(a -> a.getHoldState() == HoldState.HELD).count();
        long overdue = alerts.stream().filter(this::overdue).count();
        double avgHold = alerts.stream().filter(a -> a.getOutcome() == AmlOutcome.HOLD && a.getDecidedAt() != null && a.getCreatedAt() != null)
                .mapToLong(a -> Duration.between(a.getCreatedAt(), a.getDecidedAt()).toMinutes()).average().orElse(0);
        long strs = strRepository.countByTenantIdAndStatusAndSubmittedAtAfter(tenantId, StrStatus.SUBMITTED, since);
        return new Kpis(d, transactions, alerts.size(), per(alerts.size() * 1000L, transactions), decided, falsePositives, per(falsePositives * 100L, decided),
                heldOpen, overdue, BigDecimal.valueOf(avgHold).setScale(1, RoundingMode.HALF_UP), strs);
    }

    // ---------------------------------------------------------------- helpers

    private void escalate(AmlAlert a, AuthContext ctx) {
        AmlCase c = caseRepository.findFirstByTenantIdAndCustomerIdAndStatusIn(a.getTenantId(), a.getCustomerId(), NOT_CLOSED).orElseGet(() -> {
            AmlCase fresh = new AmlCase();
            fresh.setTenantId(a.getTenantId());
            fresh.setCaseNo(DocumentNumbers.next("CASE", no -> caseRepository.existsByTenantIdAndCaseNo(a.getTenantId(), no)));
            fresh.setCustomerId(a.getCustomerId());
            fresh.setCreatedBy(ctx.userId());
            return caseRepository.save(fresh);
        });
        if (c.getStatus() == CaseStatus.CLOSURE_PROPOSED) { // new evidence: the closure is reconsidered
            c.setStatus(CaseStatus.OPEN);
            c.setProposedBy(null);
            c.setProposedAt(null);
            caseRepository.save(c);
        }
        a.setStatus(AlertStatus.ESCALATED);
        a.setCaseId(c.getId());
    }

    private void settleHold(AmlAlert a, boolean release, AuthContext ctx) {
        a.setHoldState(release ? HoldState.RELEASED : HoldState.BLOCKED);
        eventPublisher.publishEvent(new AmlHoldDecided(a.getTenantId(), a.getTransactionRef(), release, a.getId(), ctx.userId()));
    }

    private AlertView view(AmlAlert a) {
        LocalDateTime at = a.getCreatedAt() == null ? LocalDateTime.now() : a.getCreatedAt();
        List<AmlEvent> recent = eventRepository.findByTenantIdAndCustomerIdAndOccurredAtBetweenOrderByOccurredAt(a.getTenantId(), a.getCustomerId(),
                at.minusDays(30), at.plusDays(1));
        String caseNo = a.getCaseId() == null ? null : caseRepository.findById(a.getCaseId()).map(AmlCase::getCaseNo).orElse(null);
        return new AlertView(a, overdue(a), recent, caseNo);
    }

    private CaseView caseView(AmlCase c) {
        CustomerKycView customer = customerService.getForKyc(c.getTenantId(), c.getCustomerId());
        CustomerRiskDirectory.CustomerRisk risk = riskDirectory.risk(c.getTenantId(), c.getCustomerId());
        List<AmlEvent> pattern = eventRepository.findByTenantIdAndCustomerIdAndOccurredAtBetweenOrderByOccurredAt(c.getTenantId(), c.getCustomerId(),
                LocalDateTime.now().minusDays(90), LocalDateTime.now().plusDays(1));
        return new CaseView(c, customer.customerNo(), customer.displayName(), risk.risk() == null ? null : risk.risk().name(), risk.pep(),
                alertRepository.findByCaseIdOrderByCreatedAt(c.getId()), pattern,
                strRepository.findByCaseIdOrderByCreatedAt(c.getId()).stream().map(StrSummary::of).toList());
    }

    private boolean overdue(AmlAlert a) {
        return a.getHoldState() == HoldState.HELD && a.getDueAt() != null && a.getDueAt().isBefore(LocalDateTime.now());
    }

    /** Case data is confidential: each view is on the audit trail (W-70). */
    private void viewed(UUID tenantId, String type, UUID id) {
        auditWriter.write(new AuditWriter.Entry(tenantId, "VIEW", type, id.toString(), null, null));
    }

    private static void requireOpen(AmlAlert a) {
        if (a.getStatus() != AlertStatus.OPEN) throw new AfriException("Alert " + a.getAlertNo() + " is already " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
    }

    private static void requireHeld(AmlAlert a) {
        if (a.getHoldState() != HoldState.HELD) throw new AfriException("Alert " + a.getAlertNo() + " holds no payment", ResponseEnum.VALIDATION_ERROR);
    }

    private static void validate(Settings r) {
        if (r == null || r.cashThreshold() == null || r.cashThreshold().signum() <= 0 || r.rapidMinimum() == null || r.rapidMinimum().signum() < 0
                || r.dormantMinimum() == null || r.dormantMinimum().signum() < 0) {
            throw new AfriException("Give positive amounts for the cash threshold, rapid in-out and dormancy", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.structuringFloorPercent() < 1 || r.structuringFloorPercent() > 99 || r.structuringCount() < 2 || r.velocityCount() < 1 || r.dormantDays() < 30) {
            throw new AfriException("Structuring floor 1-99%, at least 2 deposits; velocity at least 1; dormancy at least 30 days", ResponseEnum.VALIDATION_ERROR);
        }
        if (!(0 < r.alertScore() && r.alertScore() <= r.holdScore() && r.holdScore() <= r.blockScore() && r.blockScore() <= 100)) {
            throw new AfriException("Scores must rise: 0 < alert <= hold <= block <= 100", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.holdSlaMinutes() < 15) throw new AfriException("Give held payments at least 15 minutes", ResponseEnum.VALIDATION_ERROR);
    }

    private AmlSettings fresh(UUID tenantId, AuthContext ctx) {
        AmlSettings s = new AmlSettings();
        s.setTenantId(tenantId);
        s.setCreatedBy(ctx.userId());
        return s;
    }

    private static BigDecimal per(long part, long whole) {
        return whole == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }

    private AmlAlert findAlert(UUID id, AuthContext ctx) {
        return alertRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Alert not found", ResponseEnum.NOT_FOUND));
    }

    private AmlCase findCase(UUID id, AuthContext ctx) {
        return caseRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Case not found", ResponseEnum.NOT_FOUND));
    }

    private StrReport findStr(UUID id, AuthContext ctx) {
        return strRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("STR not found", ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("AML monitoring is per institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return Objects.requireNonNull(ctx.tenantId());
    }
}
