package tz.com.microfinace.fraud.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.entities.FraudCase;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.fraud.repositories.FraudAlertRepository;
import tz.com.microfinace.fraud.repositories.FraudCaseRepository;
import tz.com.microfinace.fraud.repositories.FraudSettingsRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Fraud alerts (BP-39): raised by the detectors, one per signal, subject and window (a repeat counts as an occurrence),
 * published as FRAUD_ALERT_RAISED; triaged by a risk officer into a case or dismissed as a false positive (the dismissal
 * rate per rule is what rule tuning works from).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudAlerts {
    static final JsonMapper JSON = JsonMapper.builder().build();

    private final FraudAlertRepository alertRepository;
    private final FraudCaseRepository caseRepository;
    private final FraudSettingsRepository settingsRepository;
    private final ApplicationEventPublisher eventPublisher;

    /** compliance.alert.v1 FRAUD_ALERT_RAISED (MF-DEV-04): for the security and risk officers' consoles. */
    public record FraudAlertRaised(UUID tenantId, UUID alertId, String alertNo, FraudAlert.Type type, String ruleCode, int score, String summary) {
    }

    public record Signal(UUID tenantId, FraudAlert.Type type, String ruleCode, FraudAlert.Subject subjectType, UUID subjectId, String subjectLabel, int score,
                         String summary, Object evidence, String dedupeKey) {
    }

    public record Triage(String reason) {
    }

    public record RuleStats(String ruleCode, long raised, long open, long dismissed, long escalated, double falsePositiveRate) {
    }

    @Transactional
    public FraudAlert raise(Signal s) {
        FraudAlert a = alertRepository.findByTenantIdAndDedupeKey(s.tenantId(), s.dedupeKey()).orElse(null);
        if (a != null) {
            if (a.getStatus() == FraudAlert.Status.OPEN) {
                a.setOccurrences(a.getOccurrences() + 1);
                a.setScore(Math.max(a.getScore(), s.score()));
                a.setSummary(trim(s.summary(), 1000));
                a.setEvidence(s.evidence() == null ? a.getEvidence() : JSON.writeValueAsString(s.evidence()));
                alertRepository.save(a);
            }
            return a; // a dismissed or escalated signal in the same window is not raised again
        }
        a = new FraudAlert();
        a.setTenantId(s.tenantId());
        a.setAlertNo(DocumentNumbers.next("FA", no -> alertRepository.existsByTenantIdAndAlertNo(s.tenantId(), no)));
        a.setType(s.type());
        a.setRuleCode(s.ruleCode());
        a.setSubjectType(s.subjectType());
        a.setSubjectId(s.subjectId());
        a.setSubjectLabel(trim(s.subjectLabel(), 200));
        a.setScore(Math.min(100, Math.max(0, s.score())));
        a.setSummary(trim(s.summary(), 1000));
        a.setEvidence(s.evidence() == null ? null : JSON.writeValueAsString(s.evidence()));
        a.setDedupeKey(trim(s.dedupeKey(), 200));
        alertRepository.save(a);
        log.warn("FRAUD_ALERT_RAISED {} {} {} score {} on {} {}: {}", a.getAlertNo(), a.getType(), a.getRuleCode(), a.getScore(), a.getSubjectType(),
                a.getSubjectLabel(), a.getSummary());
        eventPublisher.publishEvent(new FraudAlertRaised(a.getTenantId(), a.getId(), a.getAlertNo(), a.getType(), a.getRuleCode(), a.getScore(), a.getSummary()));
        return a;
    }

    /** For a caller about to refuse what it was asked: the alert survives the refusal. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public FraudAlert raiseIndependently(Signal s) {
        return raise(s);
    }

    @Transactional(readOnly = true)
    public List<FraudAlert> alerts(String status, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (status == null || status.isBlank() || "OPEN".equalsIgnoreCase(status)) {
            return alertRepository.findByTenantIdAndStatusInOrderByScoreDescCreatedAtDesc(tenantId, List.of(FraudAlert.Status.OPEN));
        }
        if ("ALL".equalsIgnoreCase(status)) return alertRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        return alertRepository.findByTenantIdAndStatusInOrderByScoreDescCreatedAtDesc(tenantId, List.of(FraudAlert.Status.valueOf(status.toUpperCase(Locale.ROOT))));
    }

    @Transactional(readOnly = true)
    public FraudAlert get(UUID id, AuthContext ctx) {
        return find(id, ctx);
    }

    @Transactional
    public FraudAlert dismiss(UUID id, Triage t, AuthContext ctx) {
        FraudAlert a = find(id, ctx);
        if (a.getStatus() != FraudAlert.Status.OPEN) throw new AfriException("The alert is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (t == null || t.reason() == null || t.reason().isBlank()) throw new AfriException("Say why it is not fraud", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(FraudAlert.Status.DISMISSED);
        a.setTriagedBy(ctx.userId());
        a.setTriagedAt(LocalDateTime.now());
        a.setTriageReason(t.reason().trim());
        return alertRepository.save(a);
    }

    /** Links open alerts to a case (they become ESCALATED). */
    @Transactional
    public void attach(FraudCase c, Collection<UUID> alertIds, UUID actorId) {
        for (UUID id : alertIds) {
            FraudAlert a = alertRepository.findByIdAndTenantId(id, c.getTenantId()).orElseThrow(() -> new AfriException("Alert " + id + " not found", ResponseEnum.NOT_FOUND));
            if (a.getStatus() == FraudAlert.Status.DISMISSED) throw new AfriException("Alert " + a.getAlertNo() + " was dismissed", ResponseEnum.VALIDATION_ERROR);
            if (a.getCaseId() != null && !a.getCaseId().equals(c.getId())) throw new AfriException("Alert " + a.getAlertNo() + " is already in a case", ResponseEnum.VALIDATION_ERROR);
            a.setStatus(FraudAlert.Status.ESCALATED);
            a.setCaseId(c.getId());
            a.setTriagedBy(actorId);
            a.setTriagedAt(LocalDateTime.now());
            alertRepository.save(a);
        }
    }

    /** Alerts per rule and how many were false positives: what rule tuning starts from. */
    @Transactional(readOnly = true)
    public Map<String, Object> stats(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Map<String, long[]> by = new TreeMap<>();
        for (FraudAlert a : alertRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)) {
            long[] c = by.computeIfAbsent(a.getRuleCode(), k -> new long[4]);
            c[0]++;
            c[1 + a.getStatus().ordinal()]++;
        }
        List<RuleStats> rules = by.entrySet().stream().map(e -> {
            long[] c = e.getValue();
            long decided = c[2] + c[3];
            return new RuleStats(e.getKey(), c[0], c[1], c[2], c[3], decided == 0 ? 0 : Math.round(c[2] * 1000.0 / decided) / 10.0);
        }).toList();
        Map<String, Long> cases = new TreeMap<>();
        caseRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).forEach(c -> cases.merge(c.getStatus() == FraudCase.Status.CLOSED
                ? "CLOSED_" + c.getOutcome() : c.getStatus().name(), 1L, Long::sum));
        return Map.of("rules", rules, "cases", cases, "asOf", LocalDate.now().toString());
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public FraudSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            FraudSettings s = new FraudSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public FraudSettings updateSettings(FraudSettings r, String reason, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || reason == null || reason.isBlank()) throw new AfriException("Give the thresholds and the reason (rule tuning)", ResponseEnum.VALIDATION_ERROR);
        if (r.getSharedPhoneAlert() < 2 || r.getSharedPhoneBlock() < r.getSharedPhoneAlert() || r.getAlertScore() < 1 || r.getFreezeScore() < r.getAlertScore()
                || r.getVisitWindowDays() < 1 || r.getHandoverDays() < 1 || r.getFarCollections() < 1 || r.getExportThreshold() < 1 || r.getRingMinSize() < 2
                || r.getWorkStartHour() < 0 || r.getWorkEndHour() > 24 || r.getWorkStartHour() >= r.getWorkEndHour()) {
            throw new AfriException("Thresholds out of range (block >= alert, freeze >= alert score, working hours start before they end)", ResponseEnum.VALIDATION_ERROR);
        }
        FraudSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(FraudSettings::new);
        UUID id = s.getId();
        org.springframework.beans.BeanUtils.copyProperties(r, s, "id", "tenantId", "createdBy", "createdAt", "updatedBy", "updatedAt", "deletedAt");
        s.setId(id);
        s.setTenantId(tenantId);
        log.info("Fraud thresholds of tenant {} changed by {}: {}", tenantId, ctx.userId(), reason.trim());
        return settingsRepository.save(s);
    }

    private FraudAlert find(UUID id, AuthContext ctx) {
        return alertRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Alert not found", ResponseEnum.NOT_FOUND));
    }

    static String trim(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
