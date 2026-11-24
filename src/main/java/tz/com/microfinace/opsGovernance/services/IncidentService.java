package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.IncidentEventRepository;
import tz.com.microfinace.opsGovernance.repositories.IncidentRepository;
import tz.com.microfinace.opsGovernance.repositories.IncidentTaskRepository;
import tz.com.microfinace.opsGovernance.repositories.RegulatoryReportRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Major ICT incident management (BP-74): log, classify, declare, notify the affected institutions, draft their
 * regulatory reports, recover with a checklist, review within 10 working days and track the actions to closure.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IncidentService {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    static final List<String> RECOVERY = List.of("Contain the cause", "Recover the service", "Verify data integrity (run the integrity check)",
            "Reconcile money: subledgers, tills and provider statements", "Confirm recovery with the affected institutions");

    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository eventRepository;
    private final IncidentTaskRepository taskRepository;
    private final RegulatoryReportRepository reportRepository;
    private final TenantService tenantService;
    private final IntegrityCheck integrityCheck;

    public record DetectRequest(String title, String description, IncidentCategory category, PlatformComponent component, LocalDateTime startedAt,
                                String publicMessage) {
    }

    public record ClassifyRequest(Set<UUID> affectedTenants, Integer customersAffected, Boolean dataLost, BigDecimal moneyAtRisk, String reputationalImpact) {
    }

    public record UpdateRequest(String text, String publicMessage, IncidentStatus status) {
    }

    public record TaskDone(String outcome) {
    }

    public record Action(String title, UUID owner, LocalDate dueOn) {
    }

    public record ReviewRequest(String rootCause, List<Action> actions) {
    }

    public record IncidentView(Incident incident, long durationMinutes, List<String> majorCriteria, List<IncidentEvent> timeline, List<IncidentTask> tasks,
                               List<RegulatoryReport> reports) {
    }

    /** What an affected institution sees (no internal detail). */
    public record Notice(UUID incidentId, String incidentNo, String title, IncidentStatus status, int severity, LocalDateTime startedAt,
                         LocalDateTime resolvedAt, String message) {
    }

    // ---------------------------------------------------------------- platform: the incident workspace

    @Transactional
    public IncidentView detect(DetectRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        if (r == null || blank(r.title()) || r.category() == null || r.component() == null) {
            throw new AfriException("Give the title, category and component", ResponseEnum.VALIDATION_ERROR);
        }
        Incident i = open(r.title().trim(), r.description(), r.category(), r.component(), r.startedAt(), r.publicMessage(), false, ctx.userId());
        return view(i);
    }

    @Transactional
    public IncidentView classify(UUID id, ClassifyRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        if (i.getStatus() == IncidentStatus.CLOSED) throw new AfriException("The incident is closed", ResponseEnum.VALIDATION_ERROR);
        if (r.affectedTenants() != null) i.setAffectedTenants(new HashSet<>(r.affectedTenants()));
        if (r.customersAffected() != null) i.setCustomersAffected(Math.max(0, r.customersAffected()));
        if (r.dataLost() != null) i.setDataLost(r.dataLost());
        if (r.moneyAtRisk() != null) i.setMoneyAtRisk(r.moneyAtRisk().max(BigDecimal.ZERO));
        if (r.reputationalImpact() != null) {
            String level = r.reputationalImpact().trim().toUpperCase(Locale.ROOT);
            if (!Set.of("LOW", "MEDIUM", "HIGH").contains(level)) throw new AfriException("Reputational impact is LOW, MEDIUM or HIGH", ResponseEnum.VALIDATION_ERROR);
            i.setReputationalImpact(level);
        }
        if (i.getIncidentManager() == null) i.setIncidentManager(ctx.userId());
        reclassify(i);
        return view(incidentRepository.save(i));
    }

    @Transactional
    public IncidentView update(UUID id, UpdateRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        if (i.getStatus() == IncidentStatus.CLOSED) throw new AfriException("The incident is closed", ResponseEnum.VALIDATION_ERROR);
        if (r.publicMessage() != null) i.setPublicMessage(blank(r.publicMessage()) ? null : r.publicMessage().trim());
        if (!blank(r.text())) event(i, "UPDATE", r.text().trim());
        if (r.status() != null && r.status() != i.getStatus()) {
            switch (r.status()) {
                case MITIGATED -> {
                    if (i.getStatus() != IncidentStatus.OPEN) throw new AfriException("Only an open incident is mitigated", ResponseEnum.VALIDATION_ERROR);
                }
                case RESOLVED -> {
                    if (i.getStatus() == IncidentStatus.RESOLVED) break;
                    i.setResolvedAt(LocalDateTime.now());
                    i.setReviewDue(workingDaysAfter(LocalDate.now(), 10));
                }
                case OPEN, CLOSED -> throw new AfriException("Close it with the close action; it cannot go back to OPEN", ResponseEnum.VALIDATION_ERROR);
            }
            i.setStatus(r.status());
            event(i, "STATUS", "Status " + r.status() + (r.status() == IncidentStatus.RESOLVED ? "; review due " + i.getReviewDue() : ""));
            reclassify(i); // the duration is now known
        }
        return view(incidentRepository.save(i));
    }

    @Transactional
    public IncidentView taskDone(UUID id, UUID taskId, TaskDone r, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        IncidentTask t = taskRepository.findById(taskId).filter(x -> x.getIncidentId().equals(i.getId()))
                .orElseThrow(() -> new AfriException("Task not found", ResponseEnum.NOT_FOUND));
        if (t.getDoneAt() != null) throw new AfriException("The task is already done", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.outcome())) throw new AfriException("Say what was done", ResponseEnum.VALIDATION_ERROR);
        done(i, t, r.outcome().trim(), ctx.userId());
        return view(i);
    }

    /** Runs the integrity check for the recovery checklist (BP-74 step 5) and records what it found. */
    @Transactional
    public IncidentView verifyIntegrity(UUID id, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        IntegrityCheck.Result r = integrityCheck.run(false);
        String outcome = r.ok() ? "Integrity check passed: " + r.tenants().size() + " institution(s), ledgers balanced, audit chains intact, subledgers agree"
                : "Integrity check failed: " + summary(r);
        event(i, "INTEGRITY_CHECK", outcome);
        if (r.ok()) {
            taskRepository.findByIncidentIdOrderByCreatedAt(i.getId()).stream()
                    .filter(t -> t.getDoneAt() == null && t.getKind() == IncidentTask.Kind.RECOVERY && (t.getTitle().startsWith("Verify data integrity")
                            || t.getTitle().startsWith("Reconcile money")))
                    .forEach(t -> done(i, t, outcome, ctx.userId()));
        }
        return view(i);
    }

    /** Post-incident review (BP-74 step 6): root cause and actions with owners and due dates. */
    @Transactional
    public IncidentView review(UUID id, ReviewRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        if (i.getStatus() != IncidentStatus.RESOLVED) throw new AfriException("Review a resolved incident", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.rootCause())) throw new AfriException("Give the root cause", ResponseEnum.VALIDATION_ERROR);
        i.setRootCause(r.rootCause().trim());
        i.setReviewedAt(LocalDateTime.now());
        i.setReviewedBy(ctx.userId());
        for (Action a : Optional.ofNullable(r.actions()).orElse(List.of())) {
            if (blank(a.title()) || a.owner() == null || a.dueOn() == null) {
                throw new AfriException("Each action needs a title, an owner and a due date", ResponseEnum.VALIDATION_ERROR);
            }
            IncidentTask t = new IncidentTask();
            t.setIncidentId(i.getId());
            t.setKind(IncidentTask.Kind.ACTION);
            t.setTitle(a.title().trim());
            t.setOwner(a.owner());
            t.setDueOn(a.dueOn());
            t.setCreatedBy(ctx.userId());
            taskRepository.save(t);
        }
        event(i, "REVIEW", "Post-incident review" + (i.getReviewDue() != null && LocalDate.now().isAfter(i.getReviewDue()) ? " (late; due " + i.getReviewDue() + ")" : "")
                + ": " + i.getRootCause());
        return view(incidentRepository.save(i));
    }

    /** Closed once resolved, reviewed and every checklist step and action done. */
    @Transactional
    public IncidentView close(UUID id, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        if (i.getStatus() != IncidentStatus.RESOLVED) throw new AfriException("Resolve the incident first", ResponseEnum.VALIDATION_ERROR);
        if (i.getReviewedAt() == null) throw new AfriException("Hold the post-incident review first", ResponseEnum.VALIDATION_ERROR);
        List<String> open = taskRepository.findByIncidentIdOrderByCreatedAt(i.getId()).stream().filter(t -> t.getDoneAt() == null).map(IncidentTask::getTitle).toList();
        if (!open.isEmpty()) throw new AfriException("Still open: " + String.join("; ", open), ResponseEnum.VALIDATION_ERROR);
        if (i.isMajor()) {
            for (UUID tenant : i.getAffectedTenants()) generate(i, tenant, RegulatoryReport.Stage.FINAL);
        }
        i.setStatus(IncidentStatus.CLOSED);
        i.setClosedAt(LocalDateTime.now());
        event(i, "STATUS", "Closed");
        return view(incidentRepository.save(i));
    }

    /** Drafts the intermediate (or another) report for every affected institution. */
    @Transactional
    public IncidentView report(UUID id, RegulatoryReport.Stage stage, AuthContext ctx) {
        requirePlatform(ctx);
        Incident i = find(id);
        if (!i.isMajor()) throw new AfriException("Regulatory reports are for major incidents", ResponseEnum.VALIDATION_ERROR);
        for (UUID tenant : i.getAffectedTenants()) generate(i, tenant, stage);
        return view(i);
    }

    @Transactional(readOnly = true)
    public IncidentView get(UUID id, AuthContext ctx) {
        requirePlatform(ctx);
        return view(find(id));
    }

    @Transactional(readOnly = true)
    public List<Incident> list(boolean all, AuthContext ctx) {
        requirePlatform(ctx);
        return all ? incidentRepository.findTop100ByOrderByDetectedAtDesc() : incidentRepository.findByStatusNotOrderByDetectedAtDesc(IncidentStatus.CLOSED);
    }

    // ---------------------------------------------------------------- institutions: notices and their reports

    @Transactional(readOnly = true)
    public List<Notice> notices(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return incidentRepository.majorAffecting(tenantId).stream().map(i -> new Notice(i.getId(), i.getIncidentNo(), i.getTitle(), i.getStatus(), i.getSeverity(),
                i.getStartedAt(), i.getResolvedAt(), i.getPublicMessage())).toList();
    }

    @Transactional(readOnly = true)
    public List<RegulatoryReport> tenantReports(AuthContext ctx) {
        return reportRepository.findByTenantIdOrderByDeadlineDesc(requireTenant(ctx));
    }

    /** The institution's compliance officer submitted the report to its regulator. */
    @Transactional
    public RegulatoryReport submitted(UUID reportId, String regulatorReference, AuthContext ctx) {
        RegulatoryReport r = reportRepository.findByIdAndTenantId(reportId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Report not found", ResponseEnum.NOT_FOUND));
        if (r.getSubmittedAt() != null) throw new AfriException("Already recorded as submitted", ResponseEnum.VALIDATION_ERROR);
        r.setSubmittedAt(LocalDateTime.now());
        r.setSubmittedBy(ctx.userId());
        r.setRegulatorReference(blank(regulatorReference) ? null : regulatorReference.trim());
        incidentRepository.findById(r.getIncidentId()).ifPresent(i -> event(i, "UPDATE", r.getStage() + " report submitted by institution " + r.getTenantId()
                + (r.getSubmittedAt().isAfter(r.getDeadline()) ? " (after the deadline " + TS.format(r.getDeadline()) + ")" : "")));
        return reportRepository.save(r);
    }

    // ---------------------------------------------------------------- automatic incidents

    /** The daily or a manual integrity check failed: a data-integrity (or, for a broken audit chain, security) incident. */
    @EventListener
    @Transactional
    public void on(IntegrityCheck.IntegrityFailed e) {
        IntegrityCheck.Result r = e.result();
        boolean chain = !r.platformAuditIntact() || r.failures().stream().anyMatch(t -> !t.auditIntact());
        String title = chain ? "Audit trail chain broken" : "Ledger integrity check failed";
        if (incidentRepository.findFirstByAutomaticTrueAndTitleAndStatusNot(title, IncidentStatus.CLOSED).isPresent()) return; // already being handled
        Incident i = open(title, summary(r), chain ? IncidentCategory.SECURITY : IncidentCategory.DATA_INTEGRITY,
                chain ? PlatformComponent.IDENTITY : PlatformComponent.LEDGER, r.at(), null, true, null);
        i.setAffectedTenants(new HashSet<>(r.failures().stream().map(IntegrityCheck.TenantResult::tenantId).toList()));
        if (chain) i.setReputationalImpact("HIGH"); // tampering with records is presumed until shown otherwise
        reclassify(i);
        incidentRepository.save(i);
    }

    /** An integration switched to its secondary provider by itself: a third-party incident (BP-74, BP-76) while the primary is out. */
    @EventListener
    @Transactional
    public void on(tz.com.microfinace.integration.services.ProviderRouter.ProviderFailedOver e) {
        String title = "Provider failover: " + e.service() + (tz.com.microfinace.integration.services.ProviderRouter.ALL.equals(e.tenantScope()) ? "" : " (" + e.tenantScope() + ")");
        if (incidentRepository.findFirstByAutomaticTrueAndTitleAndStatusNot(title, IncidentStatus.CLOSED).isPresent()) return;
        PlatformComponent component = switch (e.service()) {
            case "payment-rail" -> PlatformComponent.PAYMENTS;
            case "credit-bureau" -> PlatformComponent.ORIGINATION;
            default -> PlatformComponent.COMPLIANCE;
        };
        Incident i = open(title, "The primary provider failed and traffic moved to the secondary: " + e.reason() + ". Find the cause with the supplier and switch back "
                + "when it is fixed (the route also tries the primary again by itself).", IncidentCategory.THIRD_PARTY, component, LocalDateTime.now(), null, true, null);
        reclassify(i);
        incidentRepository.save(i);
    }

    // ---------------------------------------------------------------- helpers

    private Incident open(String title, String description, IncidentCategory category, PlatformComponent component, LocalDateTime startedAt,
                          String publicMessage, boolean automatic, UUID actorId) {
        LocalDateTime now = LocalDateTime.now();
        Incident i = new Incident();
        i.setIncidentNo(DocumentNumbers.next("INC", incidentRepository::existsByIncidentNo));
        i.setTitle(title);
        i.setDescription(blank(description) ? null : description.length() > 4000 ? description.substring(0, 3997) + "..." : description.trim());
        i.setCategory(category);
        i.setComponent(component);
        i.setStartedAt(startedAt == null || startedAt.isAfter(now) ? now : startedAt);
        i.setDetectedAt(now);
        i.setPublicMessage(blank(publicMessage) ? null : publicMessage.trim());
        i.setAutomatic(automatic);
        i.setCreatedBy(actorId);
        incidentRepository.save(i);
        event(i, "DETECTED", (automatic ? "Raised by the system: " : "Logged: ") + title + " (" + category + ", " + component + ", " + component.tier() + ")");
        for (String step : RECOVERY) {
            IncidentTask t = new IncidentTask();
            t.setIncidentId(i.getId());
            t.setKind(IncidentTask.Kind.RECOVERY);
            t.setTitle(step);
            t.setCreatedBy(actorId);
            taskRepository.save(t);
        }
        log.warn("Incident {} {}: {}", i.getIncidentNo(), automatic ? "raised automatically" : "logged", title);
        return i;
    }

    /** Severity and MAJOR from the criteria; becoming major declares it and drafts the initial reports. */
    private void reclassify(Incident i) {
        IncidentClassifier.Classification c = IncidentClassifier.classify(i, LocalDateTime.now());
        boolean wasMajor = i.isMajor();
        int before = i.getSeverity();
        i.setSeverity(c.severity());
        i.setMajor(c.major() || wasMajor); // once declared, it stays major for reporting
        i.setClassificationReason(c.criteria().isEmpty() ? "no major criterion met" : String.join("; ", c.criteria()));
        if (before != c.severity() || c.major() != wasMajor) event(i, "CLASSIFIED", "Severity " + c.severity() + (i.isMajor() ? ", MAJOR: " : ": ") + i.getClassificationReason());
        if (i.isMajor() && !wasMajor) {
            i.setMajorDeclaredAt(LocalDateTime.now());
            event(i, "MAJOR_DECLARED", "MAJOR_INCIDENT_DECLARED; affected institutions notified: " + i.getAffectedTenants().size());
            log.error("MAJOR_INCIDENT_DECLARED {}: {} ({})", i.getIncidentNo(), i.getTitle(), i.getClassificationReason());
        }
        if (i.isMajor()) {
            for (UUID tenant : i.getAffectedTenants()) generate(i, tenant, RegulatoryReport.Stage.INITIAL);
        }
    }

    /** One report per institution and stage, in its regulator's template and deadline; existing ones are left as they are. */
    private void generate(Incident i, UUID tenantId, RegulatoryReport.Stage stage) {
        if (reportRepository.existsByIncidentIdAndTenantIdAndStage(i.getId(), tenantId, stage)) return;
        TenantResponse t = tenantService.getTenant(tenantId);
        RegulatorTemplate template = RegulatorTemplate.forCountry(t.getCountryCode());
        LocalDateTime declared = i.getMajorDeclaredAt() != null ? i.getMajorDeclaredAt() : i.getDetectedAt();
        RegulatoryReport r = new RegulatoryReport();
        r.setIncidentId(i.getId());
        r.setTenantId(tenantId);
        r.setTemplate(template.name());
        r.setStage(stage);
        r.setDeadline(template.deadline(stage, i.getDetectedAt(), declared, i.getResolvedAt()));
        r.setContent(content(i, t, template, stage));
        reportRepository.save(r);
    }

    private String content(Incident i, TenantResponse t, RegulatorTemplate template, RegulatoryReport.Stage stage) {
        IncidentClassifier.Classification c = IncidentClassifier.classify(i, LocalDateTime.now());
        StringBuilder s = new StringBuilder();
        s.append(template.title()).append(" - ").append(stage).append(" REPORT\n");
        s.append("Reporting institution: ").append(t.getLegalName()).append(t.getLicenceNo() == null ? "" : " (licence " + t.getLicenceNo() + ")")
                .append(t.getRegulator() == null ? "" : ", regulator " + t.getRegulator()).append('\n');
        s.append("ICT service provider: the core banking platform; incident ").append(i.getIncidentNo()).append('\n');
        s.append("Incident: ").append(i.getTitle()).append('\n');
        s.append("Category: ").append(i.getCategory()).append("; service: ").append(i.getComponent()).append(" (").append(i.getComponent().tier()).append(")\n");
        s.append("Started: ").append(TS.format(i.getStartedAt())).append("; detected: ").append(TS.format(i.getDetectedAt()));
        if (i.getMajorDeclaredAt() != null) s.append("; classified major: ").append(TS.format(i.getMajorDeclaredAt()));
        if (i.getResolvedAt() != null) s.append("; resolved: ").append(TS.format(i.getResolvedAt()));
        s.append("\nDuration so far: ").append(c.durationMinutes()).append(" minutes\n");
        s.append("Classification: severity ").append(i.getSeverity()).append(", major because ").append(i.getClassificationReason()).append('\n');
        s.append("Impact: institutions ").append(i.getAffectedTenants().size()).append(", customers ").append(i.getCustomersAffected())
                .append(", data lost ").append(i.isDataLost() ? "yes" : "no").append(", money at risk ").append(i.getMoneyAtRisk().toPlainString())
                .append(", reputational impact ").append(i.getReputationalImpact()).append('\n');
        s.append("Status: ").append(i.getStatus()).append('\n');
        if (i.getPublicMessage() != null) s.append("Customer communication: ").append(i.getPublicMessage()).append('\n');
        s.append("Actions taken:\n");
        for (IncidentEvent e : eventRepository.findByIncidentIdOrderByAt(i.getId())) {
            s.append("  ").append(TS.format(e.getAt())).append(' ').append(e.getKind()).append(": ").append(e.getText()).append('\n');
        }
        if (stage == RegulatoryReport.Stage.FINAL) {
            s.append("Root cause: ").append(i.getRootCause() == null ? "under review" : i.getRootCause()).append('\n');
            s.append("Remediation actions:\n");
            taskRepository.findByIncidentIdOrderByCreatedAt(i.getId()).stream().filter(x -> x.getKind() == IncidentTask.Kind.ACTION).forEach(x -> s.append("  - ")
                    .append(x.getTitle()).append(" (due ").append(x.getDueOn()).append(x.getDoneAt() != null ? ", done" : "").append(")\n"));
        }
        return s.toString();
    }

    private void done(Incident i, IncidentTask t, String outcome, UUID actorId) {
        t.setDoneAt(LocalDateTime.now());
        t.setDoneBy(actorId);
        t.setOutcome(outcome.length() > 1000 ? outcome.substring(0, 997) + "..." : outcome);
        taskRepository.save(t);
        event(i, "TASK", t.getTitle() + ": " + t.getOutcome());
    }

    private void event(Incident i, String kind, String text) {
        IncidentEvent e = new IncidentEvent();
        e.setIncidentId(i.getId());
        e.setAt(LocalDateTime.now());
        e.setKind(kind);
        e.setText(text.length() > 2000 ? text.substring(0, 1997) + "..." : text);
        eventRepository.save(e);
    }

    private IncidentView view(Incident i) {
        IncidentClassifier.Classification c = IncidentClassifier.classify(i, LocalDateTime.now());
        return new IncidentView(i, c.durationMinutes(), c.criteria(), eventRepository.findByIncidentIdOrderByAt(i.getId()),
                taskRepository.findByIncidentIdOrderByCreatedAt(i.getId()), reportRepository.findByIncidentIdOrderByTenantIdAscStageAsc(i.getId()));
    }

    static String summary(IntegrityCheck.Result r) {
        List<String> parts = new ArrayList<>();
        if (!r.platformAuditIntact()) parts.add("platform audit chain: " + r.platformAuditProblem());
        for (IntegrityCheck.TenantResult t : r.failures()) {
            List<String> p = new ArrayList<>();
            if (!t.ledgerBalanced()) p.add("ledger does not balance");
            if (!t.auditIntact()) p.add("audit chain: " + t.auditProblem());
            p.addAll(t.breaks());
            parts.add(t.institution() + ": " + String.join(", ", p));
        }
        return String.join("; ", parts);
    }

    static LocalDate workingDaysAfter(LocalDate from, int days) {
        LocalDate d = from;
        int added = 0;
        while (added < days) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) added++;
        }
        return d;
    }

    private Incident find(UUID id) {
        return incidentRepository.findById(id).orElseThrow(() -> new AfriException("Incident not found", ResponseEnum.NOT_FOUND));
    }

    public static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Incidents are managed by the platform", ResponseEnum.FORBIDDEN);
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
