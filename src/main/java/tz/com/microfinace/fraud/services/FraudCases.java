package tz.com.microfinace.fraud.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.fraud.entities.*;
import tz.com.microfinace.fraud.repositories.FraudActionRepository;
import tz.com.microfinace.fraud.repositories.FraudAlertRepository;
import tz.com.microfinace.fraud.repositories.FraudCaseRepository;
import tz.com.microfinace.fraud.repositories.FraudEvidenceRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Fraud investigation (BP-39): alert → triage → case → evidence from the audit trail and devices → action (block,
 * freeze, reverse, recover, HR/legal) → root cause and rule tuning → closed by someone other than who opened it. A
 * confirmed case puts its customers' ID numbers and phones on the internal blacklist when the closer says so.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudCases {
    private static final int EVIDENCE_ROWS = 500;

    private final FraudCaseRepository caseRepository;
    private final FraudAlertRepository alertRepository;
    private final FraudEvidenceRepository evidenceRepository;
    private final FraudActionRepository actionRepository;
    private final FraudAlerts alerts;
    private final Blacklist blacklist;
    @PersistenceContext
    private EntityManager entityManager;

    public record SubjectRef(FraudAlert.Subject type, UUID id, String label) {
    }

    public record OpenRequest(FraudAlert.Type type, String title, List<UUID> alertIds, List<SubjectRef> subjects, Boolean freezeDisbursements, UUID assignTo) {
    }

    public record NoteRequest(String description, String text, UUID fileId) {
    }

    public record ActionRequest(FraudAction.Kind kind, UUID subjectId, BigDecimal amount, String reference, String note) {
    }

    public record CloseRequest(FraudCase.Outcome outcome, String rootCause, String ruleTuning, Boolean blacklist) {
    }

    public record CaseView(FraudCase fraudCase, List<SubjectRef> subjects, List<FraudAlert> alerts, List<FraudEvidence> evidence, List<FraudAction> actions) {
    }

    @Transactional
    public CaseView open(OpenRequest r, AuthContext ctx) {
        UUID tenantId = FraudAlerts.requireTenant(ctx);
        if (r == null || r.title() == null || r.title().isBlank()) throw new AfriException("Give the case a title", ResponseEnum.VALIDATION_ERROR);
        List<FraudAlert> linked = new ArrayList<>();
        for (UUID id : Optional.ofNullable(r.alertIds()).orElse(List.of())) {
            linked.add(alertRepository.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new AfriException("Alert " + id + " not found", ResponseEnum.NOT_FOUND)));
        }
        Map<UUID, SubjectRef> subjects = new LinkedHashMap<>();
        linked.forEach(a -> {
            members(a).forEach(m -> subjects.putIfAbsent(m.id(), m)); // a group's members are the customers, each one
            if (a.getSubjectId() != null && a.getSubjectType() != FraudAlert.Subject.GROUP_OF_CUSTOMERS) {
                subjects.putIfAbsent(a.getSubjectId(), new SubjectRef(a.getSubjectType(), a.getSubjectId(), a.getSubjectLabel()));
            }
        });
        Optional.ofNullable(r.subjects()).orElse(List.of()).forEach(s -> subjects.putIfAbsent(s.id(), s));
        if (subjects.isEmpty()) throw new AfriException("A case is about someone: link alerts or name the subjects", ResponseEnum.VALIDATION_ERROR);
        FraudAlert.Type type = r.type() != null ? r.type() : linked.isEmpty() ? null : linked.get(0).getType();
        if (type == null) throw new AfriException("Give the fraud type", ResponseEnum.VALIDATION_ERROR);
        FraudCase c = newCase(tenantId, type, r.title().trim(), new ArrayList<>(subjects.values()), Boolean.TRUE.equals(r.freezeDisbursements()), ctx.userId());
        c.setAssignedTo(r.assignTo() != null ? r.assignTo() : ctx.userId());
        caseRepository.save(c);
        alerts.attach(c, linked.stream().map(FraudAlert::getId).toList(), ctx.userId());
        if (c.isFreezeDisbursements()) action(c, FraudAction.Kind.FREEZE_DISBURSEMENTS, null, null, null, "Payouts to the case's customers stopped", ctx.userId());
        return view(c);
    }

    /** Opened by the system at a frozen payout (no person opened it: any risk officer may close it). */
    @Transactional
    public FraudCase openForFreeze(UUID tenantId, FraudAlert alert, List<SubjectRef> subjects) {
        FraudCase c = newCase(tenantId, alert.getType(), "Payout frozen: " + alert.getSummary(), subjects, true, null);
        caseRepository.save(c);
        alerts.attach(c, List.of(alert.getId()), null);
        action(c, FraudAction.Kind.FREEZE_DISBURSEMENTS, alert.getSubjectId(), null, null, "Frozen automatically at the payout (score " + alert.getScore() + ")", null);
        return c;
    }

    @Transactional(readOnly = true)
    public List<FraudCase> cases(boolean openOnly, AuthContext ctx) {
        UUID tenantId = FraudAlerts.requireTenant(ctx);
        return openOnly ? caseRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.complementOf(EnumSet.of(FraudCase.Status.CLOSED)))
                : caseRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public CaseView get(UUID id, AuthContext ctx) {
        return view(find(id, ctx));
    }

    @Transactional
    public CaseView assign(UUID id, UUID userId, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        c.setAssignedTo(userId == null ? ctx.userId() : userId);
        return view(caseRepository.save(c));
    }

    @Transactional
    public CaseView addAlerts(UUID id, List<UUID> alertIds, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        alerts.attach(c, Optional.ofNullable(alertIds).orElse(List.of()), ctx.userId());
        List<SubjectRef> subjects = new ArrayList<>(subjects(c));
        for (UUID a : Optional.ofNullable(alertIds).orElse(List.of())) {
            FraudAlert x = alertRepository.findByIdAndTenantId(a, c.getTenantId()).orElseThrow();
            for (SubjectRef m : members(x)) if (subjects.stream().noneMatch(s -> s.id().equals(m.id()))) subjects.add(m);
            if (x.getSubjectId() != null && x.getSubjectType() != FraudAlert.Subject.GROUP_OF_CUSTOMERS && subjects.stream().noneMatch(s -> s.id().equals(x.getSubjectId()))) {
                subjects.add(new SubjectRef(x.getSubjectType(), x.getSubjectId(), x.getSubjectLabel()));
            }
        }
        c.setSubjects(FraudAlerts.JSON.writeValueAsString(subjects));
        return view(caseRepository.save(c));
    }

    // ---------------------------------------------------------------- evidence

    @Transactional
    public CaseView addNote(UUID id, NoteRequest r, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        if (r == null || r.text() == null || r.text().isBlank()) throw new AfriException("Write the note", ResponseEnum.VALIDATION_ERROR);
        evidence(c, r.fileId() != null ? FraudEvidence.Kind.DOCUMENT : FraudEvidence.Kind.NOTE, r.description() == null ? "Note" : r.description().trim(),
                r.text().trim(), r.fileId(), ctx.userId());
        return view(c);
    }

    /** The audit trail of the subjects: changes to them, and what the people among them did, in the last 90 days. */
    @Transactional
    public CaseView collectAuditTrail(UUID id, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        List<SubjectRef> subjects = subjects(c);
        List<String> entityIds = subjects.stream().map(s -> s.id().toString()).toList();
        List<UUID> people = subjects.stream().filter(s -> s.type() == FraudAlert.Subject.OFFICER || s.type() == FraudAlert.Subject.USER).map(SubjectRef::id).toList();
        LocalDateTime since = LocalDateTime.now().minusDays(90);
        List<Object[]> rows = new ArrayList<>(entityManager.createQuery("select r.id, r.occurredAt, r.actorId, r.action, r.operation, r.entityType, r.entityId, r.ip, r.device "
                        + "from AuditRecord r where r.tenantId = :t and r.occurredAt >= :s and r.entityId in :ids order by r.id desc", Object[].class)
                .setParameter("t", c.getTenantId()).setParameter("s", since).setParameter("ids", entityIds).setMaxResults(EVIDENCE_ROWS).getResultList());
        if (!people.isEmpty()) {
            rows.addAll(entityManager.createQuery("select r.id, r.occurredAt, r.actorId, r.action, r.operation, r.entityType, r.entityId, r.ip, r.device "
                            + "from AuditRecord r where r.tenantId = :t and r.occurredAt >= :s and r.actorId in :p and r.entityType not in ('JournalLine','AuditChain') order by r.id desc", Object[].class)
                    .setParameter("t", c.getTenantId()).setParameter("s", since).setParameter("p", people).setMaxResults(EVIDENCE_ROWS).getResultList());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        Set<Object> seen = new HashSet<>();
        for (Object[] r : rows) {
            if (!seen.add(r[0])) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("auditId", r[0]);
            m.put("at", String.valueOf(r[1]));
            m.put("actor", r[2]);
            m.put("action", r[3]);
            m.put("operation", r[4]);
            m.put("entity", r[5] + ":" + r[6]);
            m.put("ip", r[7]);
            m.put("device", r[8]);
            out.add(m);
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> (Long) m.get("auditId")));
        evidence(c, FraudEvidence.Kind.AUDIT_TRAIL, out.size() + " audit record(s) of the subjects since " + since.toLocalDate()
                + " (the records stay in the hash-chained audit trail; ids listed)", FraudAlerts.JSON.writeValueAsString(out), null, ctx.userId());
        return view(c);
    }

    /** The officers' registered devices, check-ins and collections with GPS; the customers' field visits (last 90 days). */
    @Transactional
    public CaseView collectDevices(UUID id, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        LocalDateTime since = LocalDateTime.now().minusDays(90);
        Map<String, Object> out = new LinkedHashMap<>();
        for (SubjectRef s : subjects(c)) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (s.type() == FraudAlert.Subject.OFFICER || s.type() == FraudAlert.Subject.USER) {
                m.put("devices", entityManager.createQuery("select d.deviceId, d.platform, d.model, d.status, d.approvedAt from FieldDevice d where d.tenantId = :t and d.userId = :u",
                        Object[].class).setParameter("t", c.getTenantId()).setParameter("u", s.id()).getResultList());
                m.put("visits", entityManager.createQuery("select v.customerId, v.checkInAt, v.inLat, v.inLon, v.deviceId, v.outcome from FieldVisit v where v.tenantId = :t "
                        + "and v.officerId = :u and v.checkInAt >= :s order by v.checkInAt", Object[].class).setParameter("t", c.getTenantId()).setParameter("u", s.id())
                        .setParameter("s", since).setMaxResults(EVIDENCE_ROWS).getResultList());
                m.put("collections", entityManager.createQuery("select e.kind, e.amount, e.receiptNo, e.deviceId, e.occurredAt, e.latitude, e.longitude, e.handoverId "
                        + "from FieldCashEntry e where e.tenantId = :t and e.officerId = :u and e.occurredAt >= :s order by e.occurredAt", Object[].class)
                        .setParameter("t", c.getTenantId()).setParameter("u", s.id()).setParameter("s", since).setMaxResults(EVIDENCE_ROWS).getResultList());
            } else if (s.type() == FraudAlert.Subject.CUSTOMER) {
                m.put("visits", entityManager.createQuery("select v.officerId, v.checkInAt, v.inLat, v.inLon, v.deviceId, v.outcome from FieldVisit v where v.tenantId = :t "
                        + "and v.customerId = :c order by v.checkInAt", Object[].class).setParameter("t", c.getTenantId()).setParameter("c", s.id())
                        .setMaxResults(EVIDENCE_ROWS).getResultList());
            }
            if (!m.isEmpty()) out.put(s.type() + " " + s.label(), m);
        }
        evidence(c, FraudEvidence.Kind.DEVICES_AND_GPS, "Devices, visits and collections with GPS of the subjects", FraudAlerts.JSON.writeValueAsString(out), null, ctx.userId());
        return view(c);
    }

    // ---------------------------------------------------------------- actions

    @Transactional
    public CaseView act(UUID id, ActionRequest r, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        if (r == null || r.kind() == null || r.note() == null || r.note().isBlank()) throw new AfriException("Give the action and a note", ResponseEnum.VALIDATION_ERROR);
        switch (r.kind()) {
            case FREEZE_DISBURSEMENTS -> c.setFreezeDisbursements(true);
            case LIFT_FREEZE -> c.setFreezeDisbursements(false);
            case BLOCK_CUSTOMER -> {
                SubjectRef s = subjects(c).stream().filter(x -> x.type() == FraudAlert.Subject.CUSTOMER && x.id().equals(r.subjectId())).findFirst()
                        .orElseThrow(() -> new AfriException("Block one of the case's customers", ResponseEnum.VALIDATION_ERROR));
                int added = blacklist.addCustomer(c.getTenantId(), s.id(), "Case " + c.getCaseNo() + ": " + r.note().trim(), c.getId(), ctx.userId());
                if (added == 0) throw new AfriException("The customer has no ID number or phone to block, or they are already blocked", ResponseEnum.VALIDATION_ERROR);
            }
            case REVERSE, RECOVER, HR_LEGAL -> {
                if (r.reference() == null || r.reference().isBlank()) {
                    throw new AfriException("Give the reference (the reversal, the recovery receipt, the HR or legal file)", ResponseEnum.VALIDATION_ERROR);
                }
                if (r.kind() == FraudAction.Kind.RECOVER && (r.amount() == null || r.amount().signum() <= 0)) throw new AfriException("Give the amount recovered", ResponseEnum.VALIDATION_ERROR);
            }
        }
        action(c, r.kind(), r.subjectId(), r.amount(), r.reference() == null ? null : r.reference().trim(), r.note().trim(), ctx.userId());
        c.setStatus(FraudCase.Status.ACTIONED);
        caseRepository.save(c);
        return view(c);
    }

    @Transactional
    public CaseView close(UUID id, CloseRequest r, AuthContext ctx) {
        FraudCase c = active(find(id, ctx));
        if (r == null || r.outcome() == null || r.rootCause() == null || r.rootCause().isBlank() || r.ruleTuning() == null || r.ruleTuning().isBlank()) {
            throw new AfriException("Give the outcome, the root cause and what changes in the rules (or why nothing does)", ResponseEnum.VALIDATION_ERROR);
        }
        if (c.getOpenedBy() != null) AccessChangeRequest.requireDifferent(c.getOpenedBy(), ctx.userId());
        if (r.outcome() == FraudCase.Outcome.CONFIRMED_FRAUD && evidenceRepository.findByCaseIdOrderByCreatedAt(c.getId()).isEmpty()) {
            throw new AfriException("A confirmed case needs evidence on file", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.outcome() == FraudCase.Outcome.CONFIRMED_FRAUD && Boolean.TRUE.equals(r.blacklist())) {
            for (SubjectRef s : subjects(c)) {
                if (s.type() == FraudAlert.Subject.CUSTOMER) blacklist.addCustomer(c.getTenantId(), s.id(), "Confirmed fraud, case " + c.getCaseNo(), c.getId(), ctx.userId());
            }
        }
        if (c.isFreezeDisbursements()) {
            action(c, FraudAction.Kind.LIFT_FREEZE, null, null, null, "Case closed " + r.outcome(), ctx.userId());
            c.setFreezeDisbursements(false); // a confirmed fraudster stays out through the blacklist and the customer's status
        }
        c.setOutcome(r.outcome());
        c.setRootCause(r.rootCause().trim());
        c.setRuleTuning(r.ruleTuning().trim());
        c.setStatus(FraudCase.Status.CLOSED);
        c.setClosedBy(ctx.userId());
        c.setClosedAt(LocalDateTime.now());
        log.info("Fraud case {} closed {} by {}: {}", c.getCaseNo(), r.outcome(), ctx.userId(), r.rootCause());
        return view(caseRepository.save(c));
    }

    /** An open case that freezes payouts and names this customer. */
    @Transactional(readOnly = true)
    public Optional<FraudCase> freezing(UUID tenantId, UUID customerId) {
        return caseRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.complementOf(EnumSet.of(FraudCase.Status.CLOSED))).stream()
                .filter(FraudCase::isFreezeDisbursements).filter(c -> subjects(c).stream().anyMatch(s -> s.id().equals(customerId))).findFirst();
    }

    // ---------------------------------------------------------------- helpers

    FraudCase find(UUID tenantId, UUID id) {
        return caseRepository.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new AfriException("Case not found", ResponseEnum.NOT_FOUND));
    }

    private FraudCase newCase(UUID tenantId, FraudAlert.Type type, String title, List<SubjectRef> subjects, boolean freeze, UUID openedBy) {
        FraudCase c = new FraudCase();
        c.setTenantId(tenantId);
        c.setCaseNo(DocumentNumbers.next("FR", no -> caseRepository.existsByTenantIdAndCaseNo(tenantId, no)));
        c.setType(type);
        c.setTitle(FraudAlerts.trim(title, 300));
        c.setSubjects(FraudAlerts.JSON.writeValueAsString(subjects));
        c.setFreezeDisbursements(freeze);
        c.setOpenedBy(openedBy);
        c.setCreatedBy(openedBy);
        return c;
    }

    /** The members a group-of-customers alert names in its evidence. */
    private static List<SubjectRef> members(FraudAlert a) {
        if (a.getSubjectType() != FraudAlert.Subject.GROUP_OF_CUSTOMERS || a.getEvidence() == null) return List.of();
        Map<String, Object> e = FraudAlerts.JSON.readValue(a.getEvidence(), Map.class);
        List<SubjectRef> out = new ArrayList<>();
        for (Object o : (List<?>) e.getOrDefault("members", List.of())) {
            Map<?, ?> m = (Map<?, ?>) o;
            out.add(new SubjectRef(FraudAlert.Subject.CUSTOMER, UUID.fromString((String) m.get("id")), (String) m.get("label")));
        }
        return out;
    }

    private void action(FraudCase c, FraudAction.Kind kind, UUID subjectId, BigDecimal amount, String reference, String note, UUID actorId) {
        FraudAction a = new FraudAction();
        a.setCaseId(c.getId());
        a.setKind(kind);
        a.setSubjectId(subjectId);
        a.setAmount(amount);
        a.setReference(reference);
        a.setNote(FraudAlerts.trim(note, 1000));
        a.setCreatedBy(actorId);
        actionRepository.save(a);
    }

    private void evidence(FraudCase c, FraudEvidence.Kind kind, String description, String content, UUID fileId, UUID actorId) {
        FraudEvidence e = new FraudEvidence();
        e.setCaseId(c.getId());
        e.setKind(kind);
        e.setDescription(FraudAlerts.trim(description, 300));
        e.setContent(content);
        e.setFileId(fileId);
        e.setSha256(sha256(kind + "|" + description + "|" + content + "|" + fileId));
        e.setCreatedBy(actorId);
        evidenceRepository.save(e);
        if (c.getStatus() == FraudCase.Status.OPEN) {
            c.setStatus(FraudCase.Status.INVESTIGATING);
            caseRepository.save(c);
        }
    }

    List<SubjectRef> subjects(FraudCase c) {
        return FraudAlerts.JSON.readValue(c.getSubjects(), FraudAlerts.JSON.getTypeFactory().constructCollectionType(List.class, SubjectRef.class));
    }

    private CaseView view(FraudCase c) {
        return new CaseView(c, subjects(c), alertRepository.findByCaseIdOrderByCreatedAt(c.getId()), evidenceRepository.findByCaseIdOrderByCreatedAt(c.getId()),
                actionRepository.findByCaseIdOrderByCreatedAt(c.getId()));
    }

    private FraudCase find(UUID id, AuthContext ctx) {
        return caseRepository.findByIdAndTenantId(id, FraudAlerts.requireTenant(ctx)).orElseThrow(() -> new AfriException("Case not found", ResponseEnum.NOT_FOUND));
    }

    private static FraudCase active(FraudCase c) {
        if (c.getStatus() == FraudCase.Status.CLOSED) throw new AfriException("Case " + c.getCaseNo() + " is closed", ResponseEnum.VALIDATION_ERROR);
        return c;
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
