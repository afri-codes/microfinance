package tz.com.microfinace.audit.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.entities.DailyAuditReview;
import tz.com.microfinace.audit.repositories.DailyAuditReviewRepository;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.fraud.services.FraudAlerts;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.*;
import java.util.*;

/**
 * Daily security review (BP-41): for one business day of an institution, everything a security officer must look at —
 * privileged actions (users, roles, permissions, access requests, secrets read, step-ups, exports), failed sign-ins,
 * overrides of system decisions, and anything done outside working hours — then a sign-off with findings. Days left
 * unreviewed are listed so the backlog is visible.
 */
@Service
@RequiredArgsConstructor
public class DailyReviewService {
    static final Set<String> PRIVILEGED_ENTITIES = Set.of("User", "Role", "Permission", "AccessChangeRequest", "AccessReview", "AccessReviewItem",
            "UserMfa", "DataKey", "ApiClient");
    static final Set<String> PRIVILEGED_ACTIONS = Set.of("SECRET_READ", "STEP_UP_GRANTED", "STEP_UP_REFUSED", "EXPORT", "RESIDENCY_VIOLATION_BLOCKED");
    private static final int LIMIT = 500;

    private final DailyAuditReviewRepository reviewRepository;
    private final FraudAlerts fraudAlerts;
    private final TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    public record Item(Long id, LocalDateTime at, UUID actorId, String action, String entityType, String entityId, String detail) {
    }

    public record Review(LocalDate date, List<Item> privileged, List<Item> failedLogins, List<Item> overrides, List<Item> afterHours,
                         DailyAuditReview signOff) {
        public int size() {
            return privileged.size() + failedLogins.size() + overrides.size() + afterHours.size();
        }
    }

    public record SignOff(String findings, boolean escalated) {
    }

    @Transactional(readOnly = true)
    public Review review(LocalDate date, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        ZoneId zone = zone(tenantId);
        LocalDateTime from = date.atStartOfDay(zone).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        LocalDateTime to = date.plusDays(1).atStartOfDay(zone).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        List<Object[]> rows = entityManager.createQuery("select r.id, r.occurredAt, r.actorId, r.action, r.entityType, r.entityId, r.newValue from AuditRecord r "
                        + "where r.tenantId = :t and r.occurredAt >= :f and r.occurredAt < :e order by r.id", Object[].class)
                .setParameter("t", tenantId).setParameter("f", from).setParameter("e", to).getResultList();
        FraudSettings s = fraudAlerts.settings(tenantId);
        List<Item> privileged = new ArrayList<>(), failed = new ArrayList<>(), overrides = new ArrayList<>(), afterHours = new ArrayList<>();
        for (Object[] r : rows) {
            String action = (String) r[3], entity = (String) r[4], value = (String) r[6];
            Item item = new Item((Long) r[0], (LocalDateTime) r[1], (UUID) r[2], action, entity, (String) r[5], abbreviate(value));
            if ("LOGIN_FAILED".equals(action)) add(failed, item);
            else if (PRIVILEGED_ACTIONS.contains(action) || entity != null && PRIVILEGED_ENTITIES.contains(entity)) add(privileged, item);
            if (entity != null && entity.toLowerCase(Locale.ROOT).contains("override") || value != null && value.contains("\"override")) add(overrides, item);
            if (item.actorId() != null && !"LOGIN_FAILED".equals(action)) {
                ZonedDateTime local = item.at().atZone(ZoneId.systemDefault()).withZoneSameInstant(zone);
                if (local.getDayOfWeek() == DayOfWeek.SUNDAY || local.getHour() < s.getWorkStartHour() || local.getHour() >= s.getWorkEndHour()) add(afterHours, item);
            }
        }
        return new Review(date, privileged, failed, overrides, afterHours, reviewRepository.findByTenantIdAndReviewDate(tenantId, date).orElse(null));
    }

    @Transactional
    public DailyAuditReview signOff(LocalDate date, SignOff r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (!date.isBefore(LocalDate.now(zone(tenantId)))) throw new AfriException("A day is reviewed once it has ended", ResponseEnum.VALIDATION_ERROR);
        if (reviewRepository.findByTenantIdAndReviewDate(tenantId, date).isPresent()) {
            throw new AfriException("This day was already reviewed", ResponseEnum.VALIDATION_ERROR);
        }
        Review review = review(date, ctx);
        if (review.size() > 0 && (r == null || r.findings() == null || r.findings().isBlank())) {
            throw new AfriException("Record what you found (\"nothing unusual\" is an answer)", ResponseEnum.VALIDATION_ERROR);
        }
        DailyAuditReview d = new DailyAuditReview();
        d.setTenantId(tenantId);
        d.setReviewDate(date);
        d.setReviewedBy(ctx.userId());
        d.setItemsReviewed(review.size());
        d.setFindings(r == null || r.findings() == null ? null : r.findings().trim());
        d.setEscalated(r != null && r.escalated());
        return reviewRepository.save(d);
    }

    /** Past days of the last {@code days} with no sign-off. */
    @Transactional(readOnly = true)
    public List<LocalDate> unreviewed(int days, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        LocalDate today = LocalDate.now(zone(tenantId));
        Set<LocalDate> done = new HashSet<>();
        reviewRepository.findByTenantIdAndReviewDateBetweenOrderByReviewDate(tenantId, today.minusDays(days), today).forEach(x -> done.add(x.getReviewDate()));
        List<LocalDate> out = new ArrayList<>();
        for (int i = days; i >= 1; i--) if (!done.contains(today.minusDays(i))) out.add(today.minusDays(i));
        return out;
    }

    private static void add(List<Item> list, Item item) {
        if (list.size() < LIMIT) list.add(item);
    }

    private static String abbreviate(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 300) + "…";
    }

    private ZoneId zone(UUID tenantId) {
        try {
            String tz = tenantService.getSettings(tenantId).getTimeZone();
            return tz == null || tz.isBlank() ? ZoneId.systemDefault() : ZoneId.of(tz);
        } catch (RuntimeException e) {
            return ZoneId.systemDefault();
        }
    }

    private static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("The daily review is done per institution", ResponseEnum.VALIDATION_ERROR);
        return ctx.tenantId();
    }
}
