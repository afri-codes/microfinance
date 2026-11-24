package tz.com.microfinace.modelGovernance.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.riskScoring.entities.Assessment;
import tz.com.microfinace.riskScoring.repositories.AssessmentRepository;
import tz.com.microfinace.riskScoring.services.ScoringModel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.*;

/**
 * Re-scores past applications with a scorecard version from the inputs each assessment stored (BP-63), and joins what
 * happened to the loan (more than 30 days past due, or written off, is bad) and the customer's gender, age band and
 * region. Protected attributes are only used here, to test fairness, never as features (BP-62 step 2).
 */
@Component
@RequiredArgsConstructor
public class ScorecardBacktest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int CHUNK = 1000;

    private final AssessmentRepository assessmentRepository;
    @PersistenceContext
    private EntityManager entityManager;

    /**
     * @param score     the version's score and band; liveScore/liveBand what decided at the time
     * @param bad       null while there is no loan to observe
     * @param groups    gender, age and region
     */
    public record Row(UUID applicationId, LocalDateTime at, int score, String band, int liveVersion, int liveScore, String liveBand, Boolean bad,
                      Map<String, String> groups, String humanDecision, boolean overridden) {
    }

    /** The latest assessment of each application scored between the dates, re-scored with the config. */
    public List<Row> sample(UUID tenantId, ScoringModel.Config config, LocalDate from, LocalDate to) {
        Map<UUID, Assessment> latest = new LinkedHashMap<>();
        assessmentRepository.findByTenantIdAndCreatedAtBetween(tenantId, from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .sorted(Comparator.comparing(Assessment::getCreatedAt)).forEach(a -> latest.put(a.getApplicationId(), a));
        if (latest.isEmpty()) return List.of();
        Map<UUID, Boolean> outcome = outcomes(tenantId, latest.keySet());
        Map<UUID, Map<String, String>> groups = groups(tenantId, latest.values());
        List<Row> rows = new ArrayList<>();
        for (Assessment a : latest.values()) {
            ScoringModel.Score s = ScoringModel.score(config, values(a));
            rows.add(new Row(a.getApplicationId(), a.getCreatedAt(), s.score(), s.band(), a.getScorecardVersion(), a.getScore(), a.getBand(),
                    outcome.get(a.getApplicationId()), groups.getOrDefault(a.getId(), Map.of()), a.getHumanDecision(), a.isOverridden()));
        }
        return rows;
    }

    private static Map<String, BigDecimal> values(Assessment a) {
        Map<String, Object> inputs = JSON.readValue(a.getInputs(), Map.class);
        Map<String, BigDecimal> out = new HashMap<>();
        inputs.forEach((k, v) -> {
            if (v instanceof Number n) out.put(k, new BigDecimal(n.toString()));
            else if (v instanceof String s && s.matches("-?\\d+(\\.\\d+)?")) out.put(k, new BigDecimal(s));
        });
        return out;
    }

    private Map<UUID, Boolean> outcomes(UUID tenantId, Collection<UUID> applicationIds) {
        Map<UUID, Boolean> out = new HashMap<>();
        for (List<UUID> ids : chunks(applicationIds)) {
            entityManager.createQuery("select l.applicationId, l.dpd, l.status from Loan l where l.tenantId = :t and l.applicationId in :ids", Object[].class)
                    .setParameter("t", tenantId).setParameter("ids", ids).getResultList()
                    .forEach(r -> out.merge((UUID) r[0], Optional.ofNullable((Integer) r[1]).orElse(0) > 30 || r[2] == LoanStatus.WRITTEN_OFF, Boolean::logicalOr));
        }
        return out;
    }

    /** Keyed by assessment id: the age band is the customer's age when scored. */
    private Map<UUID, Map<String, String>> groups(UUID tenantId, Collection<Assessment> assessments) {
        Map<UUID, String> region = new HashMap<>();
        entityManager.createQuery("select o.id, o.region, o.name from OrgUnit o where o.tenantId = :t", Object[].class).setParameter("t", tenantId)
                .getResultList().forEach(r -> region.put((UUID) r[0], r[1] != null && !((String) r[1]).isBlank() ? (String) r[1] : (String) r[2]));
        Map<UUID, tz.com.microfinace.customer.entities.Customer> customers = new HashMap<>();
        for (List<UUID> ids : chunks(assessments.stream().map(Assessment::getCustomerId).distinct().toList())) {
            entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id in :ids", tz.com.microfinace.customer.entities.Customer.class)
                    .setParameter("t", tenantId).setParameter("ids", ids).getResultList().forEach(c -> customers.put(c.getId(), c));
        }
        Map<UUID, Map<String, String>> out = new HashMap<>();
        for (Assessment a : assessments) {
            var c = customers.get(a.getCustomerId());
            Map<String, String> g = new LinkedHashMap<>();
            g.put("gender", c == null || c.getGender() == null ? null : c.getGender().name());
            LocalDate dob = c == null ? null : c.getDateOfBirth();
            g.put("age", dob == null ? null : ageBand(Period.between(dob, a.getCreatedAt().toLocalDate()).getYears()));
            g.put("region", c == null || c.getBranchId() == null ? null : region.get(c.getBranchId()));
            out.put(a.getId(), g);
        }
        return out;
    }

    static String ageBand(int age) {
        return age < 26 ? "18-25" : age < 36 ? "26-35" : age < 51 ? "36-50" : "51+";
    }

    private static List<List<UUID>> chunks(Collection<UUID> ids) {
        List<UUID> all = new ArrayList<>(ids);
        List<List<UUID>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) out.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        return out;
    }
}
