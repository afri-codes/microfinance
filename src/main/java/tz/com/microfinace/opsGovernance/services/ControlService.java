package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.audit.services.AuditContext;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.keySecrets.services.VaultClient;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * One control library mapped to ISO/IEC 27001:2022, SOC 2, PCI DSS v4 and DORA (BP-77), with evidence collected
 * automatically every night where the platform holds it. A failed control opens a CONTROL_FAILED task for its owner,
 * closed when passing evidence follows; evidence older than the control's frequency makes it STALE.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ControlService implements ApplicationRunner {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** code, title, frameworks, frequency days, collector (null = manual), fix SLA days */
    record Seed(String code, String title, String frameworks, int frequencyDays, String collector, int slaDays) {
    }

    static final List<Seed> LIBRARY = List.of(
            new Seed("AC-01", "Staff sign in with multi-factor authentication", "ISO27001:A.8.5; SOC2:CC6.1; PCI:8.4.2; DORA:Art.9", 1, "MFA", 7),
            new Seed("AC-02", "Dormant staff accounts are disabled after 90 days", "ISO27001:A.5.18; SOC2:CC6.2; PCI:8.2.6", 7, "DORMANT_ACCOUNTS", 14),
            new Seed("AC-03", "Access changes are approved by a second person", "ISO27001:A.5.15, A.8.2; SOC2:CC6.3; PCI:7.2.4", 7, "ACCESS_CHANGES", 7),
            new Seed("LOG-01", "Audit trail is complete and tamper-evident", "ISO27001:A.8.15; SOC2:CC7.2; PCI:10.3.4; DORA:Art.10", 1, "AUDIT_CHAIN", 1),
            new Seed("FIN-01", "Ledgers balance and subledgers reconcile every day", "SOC2:PI1.4; ISO27001:A.8.16", 1, "LEDGER_INTEGRITY", 1),
            new Seed("CRY-01", "Data keys are rotated within a year", "ISO27001:A.8.24; PCI:3.7.4; SOC2:CC6.1", 7, "KEY_ROTATION", 30),
            new Seed("CRY-02", "Secrets and master keys are held in the vault", "ISO27001:A.8.24; PCI:3.6.1; DORA:Art.9", 1, "VAULT", 7),
            new Seed("BCM-01", "Backups are restored and verified every quarter", "ISO27001:A.8.13; SOC2:A1.3; DORA:Art.12", 7, "BACKUP_TEST", 14),
            new Seed("BCM-02", "Regional failover is tested twice a year", "ISO27001:A.5.30; SOC2:A1.2; DORA:Art.11, Art.12", 7, "FAILOVER_TEST", 30),
            new Seed("INC-01", "Major incidents are reviewed within 10 working days", "ISO27001:A.5.27; SOC2:CC7.4; DORA:Art.17, Art.19", 1, "INCIDENT_REVIEW", 10),
            new Seed("CHG-01", "Production releases pass the secure release gates", "ISO27001:A.8.32, A.8.25; SOC2:CC8.1; PCI:6.5.1; DORA:Art.9", 1, "RELEASE_GATES", 7),
            new Seed("VUL-01", "No known critical vulnerability is released", "ISO27001:A.8.8; PCI:6.3.3, 11.3.1; SOC2:CC7.1", 1, "VULNERABILITIES", 7),
            new Seed("TST-01", "External penetration test every year", "ISO27001:A.8.29; PCI:11.4.1; DORA:Art.24, Art.26", 7, "PEN_TEST", 30),
            new Seed("PRV-01", "Retention purge runs every month", "ISO27001:A.5.33, A.8.10; Tanzania PDPA s.29", 7, "RETENTION_PURGE", 14),
            new Seed("HR-01", "Staff complete security awareness training every year", "ISO27001:A.6.3; SOC2:CC1.4; PCI:12.6.1; DORA:Art.13", 366, null, 30),
            new Seed("SUP-01", "Critical ICT suppliers are reviewed every year", "ISO27001:A.5.19, A.5.22; SOC2:CC9.2; DORA:Art.28", 366, "SUPPLIERS", 30),
            new Seed("SUP-02", "Exit plans of critical ICT suppliers are tested every year", "ISO27001:A.5.23; DORA:Art.28(8)", 366, "SUPPLIER_EXITS", 30));

    private final ControlRepository controlRepository;
    private final EvidenceRepository evidenceRepository;
    private final ControlTaskRepository taskRepository;
    private final ResilienceTestRepository resilienceRepository;
    private final IncidentRepository incidentRepository;
    private final ReleaseRepository releaseRepository;
    private final IntegrityCheck integrityCheck;
    private final VaultClient vault;
    private final PlatformTransactionManager transactionManager;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private SupplierService suppliers;
    @PersistenceContext
    private EntityManager entityManager;

    @Value("${security.mfa.staff-required:true}")
    private boolean mfaRequired;

    public record ControlView(Control control, Evidence latest, List<ControlTask> openTasks) {
    }

    public record FrameworkSummary(String framework, int controls, int passing, int failing, int noEvidence, int stale) {
    }

    public record ManualEvidence(Boolean passed, String summary, UUID fileId, Evidence.Source source) {
    }

    record Outcome(boolean passed, String summary, Map<String, Object> details) {
    }

    @Override
    public void run(ApplicationArguments args) {
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            int added = 0;
            for (Seed seed : LIBRARY) {
                Control existing = controlRepository.findByCode(seed.code()).orElse(null);
                if (existing != null) {
                    if (existing.getCollector() == null && seed.collector() != null) { // a manual control that has since become automatic
                        existing.setCollector(seed.collector());
                        controlRepository.save(existing);
                    }
                    continue;
                }
                Control c = new Control();
                c.setCode(seed.code());
                c.setTitle(seed.title());
                c.setFrameworks(seed.frameworks());
                c.setFrequencyDays(seed.frequencyDays());
                c.setCollector(seed.collector());
                c.setFixSlaDays(seed.slaDays());
                controlRepository.save(c);
                added++;
            }
            if (added > 0) log.info("Control library: {} control(s) added", added);
        });
    }

    /** Nightly (BP-77 step 2): every automatic control, then staleness. */
    @Scheduled(cron = "${ops.evidence-cron:0 30 2 * * *}", zone = "${ops.zone:Africa/Dar_es_Salaam}")
    @SchedulerLock(name = "controlEvidence", lockAtMostFor = "PT2H")
    public void nightly() {
        AuditContext.asJob("CONTROL_EVIDENCE", () -> collect(null));
    }

    /** Collects evidence for every automatic control now; the integrity check raises an incident when it fails. */
    public List<ControlView> collect(UUID actorId) {
        IntegrityCheck.Result integrity = integrityCheck.run(true);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (Control c : controlRepository.findAllByOrderByCode()) {
            if (c.getCollector() == null) continue;
            tx.executeWithoutResult(s -> {
                Outcome o;
                try {
                    o = collector(c.getCollector(), integrity);
                } catch (RuntimeException e) {
                    o = new Outcome(false, "the collector failed: " + e.getMessage(), Map.of());
                }
                record(controlRepository.findById(c.getId()).orElseThrow(), o.passed(), o.summary(), o.details(), null, Evidence.Source.AUTOMATIC, actorId);
            });
        }
        tx.executeWithoutResult(s -> markStale());
        return list();
    }

    @Transactional
    public ControlView addEvidence(String code, ManualEvidence r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Control c = find(code);
        if (r == null || r.passed() == null || r.summary() == null || r.summary().isBlank()) {
            throw new AfriException("Say whether the control passed and what the evidence shows", ResponseEnum.VALIDATION_ERROR);
        }
        Evidence.Source source = r.source() == Evidence.Source.INTERNAL_AUDIT ? Evidence.Source.INTERNAL_AUDIT : Evidence.Source.MANUAL;
        record(c, r.passed(), r.summary().trim(), Map.of(), r.fileId(), source, ctx.userId());
        return view(c);
    }

    @Transactional
    public ControlView assignOwner(String code, UUID owner, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Control c = find(code);
        c.setOwner(owner);
        controlRepository.save(c);
        taskRepository.findByControlIdAndClosedAtIsNull(c.getId()).forEach(t -> {
            t.setOwner(owner);
            taskRepository.save(t);
        });
        return view(c);
    }

    @Transactional(readOnly = true)
    public List<ControlView> list() {
        return controlRepository.findAllByOrderByCode().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<Evidence> evidence(String code) {
        return evidenceRepository.findTop50ByControlIdOrderByCollectedAtDesc(find(code).getId());
    }

    @Transactional(readOnly = true)
    public List<ControlTask> openTasks() {
        return taskRepository.findByClosedAtIsNullOrderByDueOn();
    }

    /** Per framework, how many mapped controls pass (for the trust portal and the auditors). */
    @Transactional(readOnly = true)
    public List<FrameworkSummary> frameworks() {
        Map<String, int[]> counts = new TreeMap<>();
        for (Control c : controlRepository.findAllByOrderByCode()) {
            Set<String> fw = new TreeSet<>();
            for (String part : c.getFrameworks().split(";")) {
                String name = part.trim().split(":")[0].trim();
                if (!name.isEmpty()) fw.add(name);
            }
            for (String f : fw) {
                int[] n = counts.computeIfAbsent(f, k -> new int[5]);
                n[0]++;
                n[1 + c.getStatus().ordinal()]++;
            }
        }
        List<FrameworkSummary> out = new ArrayList<>();
        counts.forEach((f, n) -> out.add(new FrameworkSummary(f, n[0], n[1], n[2], n[3], n[4])));
        return out;
    }

    // ---------------------------------------------------------------- collectors (BP-77 step 2)

    Outcome collector(String name, IntegrityCheck.Result integrity) {
        LocalDateTime now = LocalDateTime.now();
        return switch (name) {
            case "MFA" -> {
                long active = count("select count(u) from User u where u.active = true and u.lastLogin >= :since", now.minusDays(90));
                long totp = count("select count(u) from User u where u.active = true and u.lastLogin >= :since and exists"
                        + " (select m from UserMfa m where m.userId = u.id and m.totpEnabled = true)", now.minusDays(90));
                yield new Outcome(mfaRequired, mfaRequired ? "MFA is required at every staff sign-in; " + totp + " of " + active + " active staff use an authenticator app, the others SMS codes"
                        : "MFA is NOT required for staff (security.mfa.staff-required=false)", Map.of("required", mfaRequired, "activeStaff", active, "authenticatorApp", totp));
            }
            case "DORMANT_ACCOUNTS" -> {
                long dormant = count("select count(u) from User u where u.active = true and (u.isLocked = false or u.isLocked is null)"
                        + " and ((u.lastLogin is not null and u.lastLogin < :since) or (u.lastLogin is null and u.createdAt < :since))", now.minusDays(90));
                yield new Outcome(dormant == 0, dormant == 0 ? "No active account unused for 90 days" : dormant + " active account(s) unused for 90 days or more",
                        Map.of("dormant", dormant));
            }
            case "ACCESS_CHANGES" -> {
                long decided = count("select count(a) from AccessChangeRequest a where a.decidedAt >= :since", now.minusDays(90));
                long self = count("select count(a) from AccessChangeRequest a where a.decidedAt >= :since and a.decidedBy = a.createdBy", now.minusDays(90));
                yield new Outcome(self == 0, decided + " access change(s) decided in 90 days; " + self + " by their own requester", Map.of("decided", decided, "selfApproved", self));
            }
            case "AUDIT_CHAIN" -> {
                long broken = integrity.tenants().stream().filter(t -> !t.auditIntact()).count() + (integrity.platformAuditIntact() ? 0 : 1);
                yield new Outcome(broken == 0, broken == 0 ? "Audit chains of the platform and " + integrity.tenants().size() + " institution(s) verified intact"
                        : broken + " audit chain(s) broken", Map.of("institutions", integrity.tenants().size(), "broken", broken));
            }
            case "LEDGER_INTEGRITY" -> {
                List<IntegrityCheck.TenantResult> bad = integrity.tenants().stream().filter(t -> !t.ledgerBalanced() || !t.breaks().isEmpty()).toList();
                yield new Outcome(bad.isEmpty(), bad.isEmpty() ? "Ledgers of " + integrity.tenants().size() + " institution(s) balance and reconcile"
                        : bad.size() + " institution(s) out of balance or with reconciliation breaks", Map.of("failures", bad.stream().map(t -> t.institution() + ": "
                        + (t.ledgerBalanced() ? "" : "unbalanced ") + String.join(", ", t.breaks())).toList()));
            }
            case "KEY_ROTATION" -> {
                long overdue = count("select count(k) from DataKey k where k.status = tz.com.microfinace.keySecrets.entities.KeyStatus.ACTIVE"
                        + " and k.rotateBy < :today", LocalDate.now());
                yield new Outcome(overdue == 0, overdue == 0 ? "No active data key past its rotation date" : overdue + " active data key(s) past their rotation date",
                        Map.of("overdue", overdue));
            }
            case "VAULT" -> new Outcome(vault.enabled(), vault.enabled() ? "Data keys are wrapped by Vault Transit and secrets kept in Vault KV"
                    : "Vault is not enabled: master keys come from the environment", Map.of("vault", vault.enabled()));
            case "BACKUP_TEST" -> recent(ResilienceTest.Type.BACKUP_RESTORE, 92);
            case "FAILOVER_TEST" -> recent(ResilienceTest.Type.REGIONAL_FAILOVER, 183);
            case "SUPPLIERS", "SUPPLIER_EXITS" -> {
                if (suppliers == null) yield new Outcome(false, "the supplier register is not available", Map.of());
                List<String> gaps = suppliers.criticalGaps("SUPPLIER_EXITS".equals(name));
                yield new Outcome(gaps.isEmpty(), gaps.isEmpty() ? "Every active critical supplier is current" : String.join("; ", gaps), Map.of("gaps", gaps));
            }
            case "PEN_TEST" -> recent(ResilienceTest.Type.PENETRATION_TEST, 366);
            case "INCIDENT_REVIEW" -> {
                List<String> late = incidentRepository.findByMajorTrueAndResolvedAtNotNull().stream()
                        .filter(i -> i.getReviewedAt() == null && i.getReviewDue() != null && LocalDate.now().isAfter(i.getReviewDue()))
                        .map(i -> i.getIncidentNo() + " (due " + i.getReviewDue() + ")").toList();
                yield new Outcome(late.isEmpty(), late.isEmpty() ? "Every resolved major incident was reviewed on time or is not yet due"
                        : "Review overdue: " + String.join(", ", late), Map.of("overdue", late));
            }
            case "RELEASE_GATES", "VULNERABILITIES" -> {
                List<Release> deployed = releaseRepository.findByStatusInAndDeployedAtAfter(EnumSet.of(Release.Status.DEPLOYED, Release.Status.ROLLED_BACK),
                        now.minusDays(90));
                List<String> bad = new ArrayList<>();
                for (Release r : deployed) {
                    List<String> failures = "VULNERABILITIES".equals(name) ? ReleaseService.criticals(r) : ReleaseService.gateFailures(r);
                    if (!failures.isEmpty() && (r.getWaiver() == null || r.getWaiver().isBlank())) bad.add(r.getVersion() + ": " + String.join(", ", failures));
                }
                yield new Outcome(bad.isEmpty(), deployed.size() + " release(s) deployed in 90 days" + (bad.isEmpty() ? ", all through the gates" : "; without waiver: "
                        + String.join("; ", bad)), Map.of("deployed", deployed.size(), "unwaived", bad));
            }
            case "RETENTION_PURGE" -> {
                long runs = count("select count(p) from PurgeRun p where p.dryRun = false and p.createdAt >= :since", now.minusDays(35));
                yield new Outcome(runs > 0, runs > 0 ? runs + " purge run(s) in the last 35 days" : "No retention purge in the last 35 days", Map.of("runs", runs));
            }
            default -> new Outcome(false, "unknown collector " + name, Map.of());
        };
    }

    private Outcome recent(ResilienceTest.Type type, int days) {
        Optional<ResilienceTest> last = resilienceRepository.findFirstByTypeAndPassedTrueOrderByPerformedAtDesc(type);
        boolean ok = last.isPresent() && last.get().getPerformedAt().isAfter(LocalDateTime.now().minusDays(days));
        return new Outcome(ok, last.map(t -> "Last passed " + type + " on " + t.getPerformedAt().toLocalDate() + " (" + t.getComponent() + ")"
                + (ok ? "" : ", more than " + days + " days ago")).orElse("No passed " + type + " on record"), Map.of("within", days));
    }

    private long count(String jpql, Object since) {
        return entityManager.createQuery(jpql, Long.class).setParameter(jpql.contains(":today") ? "today" : "since", since).getSingleResult();
    }

    // ---------------------------------------------------------------- helpers

    private void record(Control c, boolean passed, String summary, Map<String, Object> details, UUID fileId, Evidence.Source source, UUID actorId) {
        LocalDateTime now = LocalDateTime.now();
        Evidence e = new Evidence();
        e.setControlId(c.getId());
        e.setCollectedAt(now);
        e.setSource(source);
        e.setPassed(passed);
        e.setSummary(summary.length() > 1000 ? summary.substring(0, 997) + "..." : summary);
        e.setDetails(details.isEmpty() ? null : JSON.writeValueAsString(details));
        e.setFileId(fileId);
        e.setSha256(sha256(e.getSummary() + "|" + Objects.toString(e.getDetails(), "") + "|" + Objects.toString(fileId, "") + "|" + now));
        e.setCreatedBy(actorId);
        evidenceRepository.save(e);
        c.setLastEvidenceAt(now);
        c.setStatus(passed ? Control.Status.PASSING : Control.Status.FAILING);
        controlRepository.save(c);
        List<ControlTask> open = taskRepository.findByControlIdAndClosedAtIsNull(c.getId());
        if (passed) {
            open.forEach(t -> {
                t.setClosedAt(now);
                t.setClosedByEvidence(e.getId());
                taskRepository.save(t);
            });
        } else if (open.isEmpty()) {
            ControlTask t = new ControlTask();
            t.setControlId(c.getId());
            t.setEvidenceId(e.getId());
            t.setOwner(c.getOwner());
            t.setDueOn(LocalDate.now().plusDays(c.getFixSlaDays()));
            t.setProblem(e.getSummary());
            taskRepository.save(t);
            log.warn("CONTROL_FAILED {} {}: {} (fix by {})", c.getCode(), c.getTitle(), e.getSummary(), t.getDueOn());
        }
    }

    private void markStale() {
        LocalDateTime now = LocalDateTime.now();
        for (Control c : controlRepository.findAllByOrderByCode()) {
            if (c.getLastEvidenceAt() != null && c.getStatus() == Control.Status.PASSING && c.getLastEvidenceAt().isBefore(now.minusDays(c.getFrequencyDays()))) {
                c.setStatus(Control.Status.STALE);
                controlRepository.save(c);
            }
        }
    }

    private ControlView view(Control c) {
        List<Evidence> ev = evidenceRepository.findTop50ByControlIdOrderByCollectedAtDesc(c.getId());
        return new ControlView(c, ev.isEmpty() ? null : ev.get(0), taskRepository.findByControlIdAndClosedAtIsNull(c.getId()));
    }

    private Control find(String code) {
        return controlRepository.findByCode(code == null ? "" : code.trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new AfriException("Control " + code + " not found", ResponseEnum.NOT_FOUND));
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
