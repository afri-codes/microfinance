package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Suspense ageing (BP-36): the suspense and clearing accounts that should empty within days ({@code accounting.suspense-accounts}:
 * unidentified receipts, disputed field collections, cash overage, migration, offset, refinance and meeting clearing,
 * card, outbound and remittance clearing; not interest in suspense, group funds or agent e-float, which carry balances by
 * design) are aged per branch and currency. Each balance is
 * matched against its most recent postings on the balance's side (older items are taken to have cleared first), so each
 * open item has the date it arrived. Items older than {@code accounting.suspense-max-age-days} (default 2, the BP-13
 * KPI) are escalated: the daily review logs them and publishes {@link SuspenseOverdue}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SuspenseAgeing {
    static final int[] BUCKETS = {2, 7, 30};

    private final ApplicationEventPublisher eventPublisher;
    @PersistenceContext
    private EntityManager entityManager;
    @Value("${accounting.suspense-max-age-days:2}")
    private int maxAgeDays = 2;
    @Value("${accounting.suspense-accounts:2410,2415,2430,2440,2450,2460,2480,2494,2495,2499}")
    private List<String> suspenseAccounts = List.of("2410", "2415", "2430", "2440", "2450", "2460", "2480", "2494", "2495", "2499");

    public record OpenItem(LocalDate date, BigDecimal amount, int days, String narration) {
    }

    /** One suspense account at one branch in one currency: balance, by age bucket, the oldest item and whether it is overdue. */
    public record Position(String accountCode, String accountName, UUID orgUnitId, String currency, BigDecimal balance, Map<String, BigDecimal> buckets,
                           LocalDate oldest, int oldestDays, boolean overdue, List<OpenItem> items) {
    }

    /** Published by the daily review when suspense items are past the policy age. */
    public record SuspenseOverdue(UUID tenantId, List<Position> overdue, int maxAgeDays) {
    }

    @Transactional(readOnly = true)
    public Map<String, Object> report(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        List<Position> positions = age(ctx.tenantId(), LocalDate.now());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("asOf", LocalDate.now());
        out.put("maxAgeDays", maxAgeDays);
        out.put("overdue", positions.stream().filter(Position::overdue).count());
        out.put("positions", positions);
        return out;
    }

    /** Daily review: overdue suspense is escalated. */
    @Scheduled(cron = "${accounting.suspense-review-cron:0 45 6 * * *}")
    @SchedulerLock(name = "suspenseReview", lockAtMostFor = "PT10M")
    @Transactional(readOnly = true)
    public void review() {
        for (UUID tenantId : entityManager.createQuery("select t.id from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE", UUID.class).getResultList()) {
            List<Position> overdue = age(tenantId, LocalDate.now()).stream().filter(Position::overdue).toList();
            if (overdue.isEmpty()) continue;
            overdue.forEach(p -> log.warn("SUSPENSE_OVERDUE tenant {} {} {} {}: {} open, oldest {} days", tenantId, p.accountCode(), p.orgUnitId(), p.currency(), p.balance(), p.oldestDays()));
            eventPublisher.publishEvent(new SuspenseOverdue(tenantId, overdue, maxAgeDays));
        }
    }

    List<Position> age(UUID tenantId, LocalDate asOf) {
        List<Object[]> accounts = entityManager.createQuery("select a.id, a.code, a.name from GlAccount a where a.tenantId = :t and a.code in :codes and a.header = false"
                + " order by a.code", Object[].class).setParameter("t", tenantId).setParameter("codes", suspenseAccounts).getResultList();
        List<Position> out = new ArrayList<>();
        for (Object[] a : accounts) {
            List<Object[]> balances = entityManager.createQuery("select l.orgUnitId, l.currency, sum(coalesce(l.credit, 0) - coalesce(l.debit, 0)) from JournalLine l"
                    + " where l.tenantId = :t and l.glAccountId = :a and l.businessDate <= :d group by l.orgUnitId, l.currency", Object[].class)
                    .setParameter("t", tenantId).setParameter("a", a[0]).setParameter("d", asOf).getResultList();
            for (Object[] b : balances) {
                BigDecimal balance = (BigDecimal) b[2];
                if (balance == null || balance.signum() == 0) continue;
                boolean credit = balance.signum() > 0;
                List<Object[]> lines = entityManager.createQuery("select l.businessDate, " + (credit ? "l.credit" : "l.debit") + ", l.narration from JournalLine l"
                        + " where l.tenantId = :t and l.glAccountId = :a and l.orgUnitId = :u and l.currency = :c and l.businessDate <= :d and "
                        + (credit ? "l.credit" : "l.debit") + " > 0 order by l.businessDate desc, l.createdAt desc", Object[].class)
                        .setParameter("t", tenantId).setParameter("a", a[0]).setParameter("u", b[0]).setParameter("c", b[1]).setParameter("d", asOf)
                        .setMaxResults(500).getResultList();
                out.add(position((String) a[1], (String) a[2], (UUID) b[0], (String) b[1], balance, lines, asOf));
            }
        }
        out.sort(Comparator.comparing(Position::oldestDays).reversed());
        return out;
    }

    /** The newest postings on the balance's side that make up the balance are the open items. */
    Position position(String code, String name, UUID unit, String currency, BigDecimal balance, List<Object[]> newestFirst, LocalDate asOf) {
        BigDecimal left = balance.abs();
        List<OpenItem> items = new ArrayList<>();
        for (Object[] l : newestFirst) {
            if (left.signum() <= 0) break;
            BigDecimal take = left.min((BigDecimal) l[1]);
            LocalDate date = (LocalDate) l[0];
            items.add(new OpenItem(date, take, (int) ChronoUnit.DAYS.between(date, asOf), (String) l[2]));
            left = left.subtract(take);
        }
        if (left.signum() > 0) items.add(new OpenItem(null, left, Integer.MAX_VALUE, "older than the postings read")); // very old residue
        Map<String, BigDecimal> buckets = new LinkedHashMap<>();
        for (String k : List.of("0-2", "3-7", "8-30", "31+")) buckets.put(k, BigDecimal.ZERO);
        for (OpenItem i : items) buckets.merge(bucket(i.days()), i.amount(), BigDecimal::add);
        OpenItem oldest = items.isEmpty() ? null : items.get(items.size() - 1);
        int days = oldest == null ? 0 : oldest.days();
        return new Position(code, name, unit, currency, balance.abs(), buckets, oldest == null ? null : oldest.date(), days, days > maxAgeDays, items);
    }

    static String bucket(int days) {
        if (days <= BUCKETS[0]) return "0-2";
        if (days <= BUCKETS[1]) return "3-7";
        if (days <= BUCKETS[2]) return "8-30";
        return "31+";
    }
}
