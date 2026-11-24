package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.opsGovernance.entities.PlatformComponent;
import tz.com.microfinace.opsGovernance.entities.ResilienceTest;
import tz.com.microfinace.opsGovernance.entities.ServiceTier;
import tz.com.microfinace.opsGovernance.repositories.ResilienceTestRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Resilience tests against the service tiers (BP-75): backup restores quarterly, regional failover twice a year,
 * chaos experiments monthly, a scenario exercise and a penetration test yearly. Each result is judged against its
 * tier's RPO and RTO; failover and chaos results also need the integrity check to pass afterwards.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResilienceService {
    static final Map<ResilienceTest.Type, Integer> EVERY_DAYS = Map.of(ResilienceTest.Type.BACKUP_RESTORE, 92, ResilienceTest.Type.REGIONAL_FAILOVER, 183,
            ResilienceTest.Type.CHAOS_EXPERIMENT, 31, ResilienceTest.Type.SCENARIO_EXERCISE, 366, ResilienceTest.Type.PENETRATION_TEST, 366);

    private final ResilienceTestRepository testRepository;
    private final IntegrityCheck integrityCheck;

    public record TestRequest(ResilienceTest.Type type, PlatformComponent component, UUID tenantId, LocalDateTime performedAt, Integer measuredRpoMinutes,
                              Integer measuredRtoMinutes, Boolean checksumsMatch, Integer criticalFindings, String lessons, UUID reportFileId) {
    }

    public record TierView(ServiceTier tier, int rpoMinutes, int rtoMinutes, List<PlatformComponent> components) {
    }

    public record Due(ResilienceTest.Type type, int everyDays, LocalDateTime lastPerformed, LocalDateTime lastPassed, LocalDate nextDue, boolean overdue) {
    }

    public List<TierView> tiers() {
        List<TierView> out = new ArrayList<>();
        for (ServiceTier t : ServiceTier.values()) {
            out.add(new TierView(t, t.rpoMinutes(), t.rtoMinutes(), Arrays.stream(PlatformComponent.values()).filter(c -> c.tier() == t).toList()));
        }
        return out;
    }

    @Transactional
    public ResilienceTest record(TestRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        if (r == null || r.type() == null || r.component() == null) throw new AfriException("Give the test type and component", ResponseEnum.VALIDATION_ERROR);
        ServiceTier tier = r.component().tier();
        ResilienceTest t = new ResilienceTest();
        t.setType(r.type());
        t.setComponent(r.component());
        t.setTenantId(r.tenantId());
        t.setPerformedAt(r.performedAt() == null ? LocalDateTime.now() : r.performedAt());
        t.setMeasuredRpoMinutes(r.measuredRpoMinutes());
        t.setMeasuredRtoMinutes(r.measuredRtoMinutes());
        t.setChecksumsMatch(r.checksumsMatch());
        t.setCriticalFindings(r.criticalFindings());
        t.setLessons(blank(r.lessons()) ? null : r.lessons().trim());
        t.setReportFileId(r.reportFileId());
        t.setCreatedBy(ctx.userId());
        List<String> failed = new ArrayList<>();
        switch (r.type()) {
            case BACKUP_RESTORE -> {
                need(r.measuredRtoMinutes(), "the restore time");
                if (r.measuredRtoMinutes() > tier.rtoMinutes()) failed.add("restored in " + r.measuredRtoMinutes() + " minutes, beyond the " + tier + " RTO of " + tier.rtoMinutes());
                if (!Boolean.TRUE.equals(r.checksumsMatch())) failed.add("checksums did not match");
            }
            case REGIONAL_FAILOVER -> {
                need(r.measuredRpoMinutes(), "the data loss window (RPO)");
                need(r.measuredRtoMinutes(), "the recovery time (RTO)");
                if (r.measuredRpoMinutes() > tier.rpoMinutes()) failed.add("lost " + r.measuredRpoMinutes() + " minutes of data, beyond the RPO of " + tier.rpoMinutes());
                if (r.measuredRtoMinutes() > tier.rtoMinutes()) failed.add("recovered in " + r.measuredRtoMinutes() + " minutes, beyond the RTO of " + tier.rtoMinutes());
                integrity(t, failed);
            }
            case CHAOS_EXPERIMENT -> integrity(t, failed);
            case SCENARIO_EXERCISE -> {
                if (t.getLessons() == null) failed.add("record the lessons learned");
            }
            case PENETRATION_TEST -> {
                need(r.criticalFindings(), "the number of critical findings still open");
                if (r.criticalFindings() > 0) failed.add(r.criticalFindings() + " critical finding(s) still open; fix them before sign-off");
            }
        }
        t.setPassed(failed.isEmpty());
        t.setResultReason(failed.isEmpty() ? "within " + tier + " targets" : String.join("; ", failed));
        log.info("Resilience test {} on {}: {}", r.type(), r.component(), t.isPassed() ? "passed" : "FAILED: " + t.getResultReason());
        return testRepository.save(t);
    }

    @Transactional(readOnly = true)
    public List<Due> schedule() {
        List<Due> out = new ArrayList<>();
        for (ResilienceTest.Type type : ResilienceTest.Type.values()) {
            int every = EVERY_DAYS.get(type);
            Optional<ResilienceTest> last = testRepository.findFirstByTypeOrderByPerformedAtDesc(type);
            Optional<ResilienceTest> passed = testRepository.findFirstByTypeAndPassedTrueOrderByPerformedAtDesc(type);
            LocalDate next = passed.map(p -> p.getPerformedAt().toLocalDate().plusDays(every)).orElse(LocalDate.now());
            out.add(new Due(type, every, last.map(ResilienceTest::getPerformedAt).orElse(null), passed.map(ResilienceTest::getPerformedAt).orElse(null), next,
                    passed.isEmpty() || !next.isAfter(LocalDate.now())));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<ResilienceTest> tests() {
        return testRepository.findTop100ByOrderByPerformedAtDesc();
    }

    private void integrity(ResilienceTest t, List<String> failed) {
        IntegrityCheck.Result r = integrityCheck.run(false);
        t.setIntegrityOk(r.ok());
        if (!r.ok()) failed.add("integrity check after the test failed: " + IncidentService.summary(r));
    }

    private static void need(Integer v, String what) {
        if (v == null || v < 0) throw new AfriException("Give " + what + " in minutes (or count)", ResponseEnum.VALIDATION_ERROR);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
