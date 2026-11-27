package tz.com.microfinace.reporting.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.reporting.entities.DailyMetric;
import tz.com.microfinace.reporting.repositories.DailyMetricRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * The end of day's report snapshot (BP-34 step 11): portfolio, portfolio at risk, savings, disbursements and collections
 * per branch and in total, for the closed date. Re-running a day replaces its figures.
 */
@Service
@RequiredArgsConstructor
public class DailySnapshot {
    public static final List<String> METRICS = List.of("LOANS_ACTIVE", "PORTFOLIO_OUTSTANDING", "PAR30_OUTSTANDING", "PAR90_OUTSTANDING", "PROVISION_REQUIRED",
            "SAVINGS_ACCOUNTS", "SAVINGS_BALANCE", "DISBURSED", "REPAYMENTS");

    private final DailyMetricRepository repository;
    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public String take(UUID tenantId, LocalDate date) {
        repository.deleteDay(tenantId, date);
        Map<UUID, Map<String, BigDecimal>> byBranch = new HashMap<>();
        for (Object[] r : entityManager.createQuery("select p.branchId, count(p), coalesce(sum(p.outstandingPrincipal), 0),"
                        + " coalesce(sum(case when p.dpd > 30 then p.outstandingPrincipal else 0 end), 0),"
                        + " coalesce(sum(case when p.dpd > 90 then p.outstandingPrincipal else 0 end), 0), coalesce(sum(p.provisionRequired), 0)"
                        + " from ParSnapshot p where p.tenantId = :t and p.snapshotDate = :d group by p.branchId", Object[].class)
                .setParameter("t", tenantId).setParameter("d", date).getResultList()) {
            Map<String, BigDecimal> m = byBranch.computeIfAbsent((UUID) r[0], k -> new HashMap<>());
            m.put("LOANS_ACTIVE", number(r[1]));
            m.put("PORTFOLIO_OUTSTANDING", number(r[2]));
            m.put("PAR30_OUTSTANDING", number(r[3]));
            m.put("PAR90_OUTSTANDING", number(r[4]));
            m.put("PROVISION_REQUIRED", number(r[5]));
        }
        for (Object[] r : entityManager.createQuery("select a.branchId, count(a), coalesce(sum(a.ledgerBalance), 0) from SavingsAccount a where a.tenantId = :t"
                        + " and a.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED group by a.branchId", Object[].class)
                .setParameter("t", tenantId).getResultList()) {
            Map<String, BigDecimal> m = byBranch.computeIfAbsent((UUID) r[0], k -> new HashMap<>());
            m.put("SAVINGS_ACCOUNTS", number(r[1]));
            m.put("SAVINGS_BALANCE", number(r[2]));
        }
        for (Object[] r : entityManager.createQuery("select l.branchId, t.type, coalesce(sum(t.amount), 0) from LoanTransaction t, Loan l where l.id = t.loanId"
                        + " and l.tenantId = :t and t.businessDate = :d and t.status = tz.com.microfinace.loans.entities.LoanTransactionStatus.POSTED"
                        + " and t.type in (tz.com.microfinace.loans.entities.LoanTransactionType.DISBURSEMENT, tz.com.microfinace.loans.entities.LoanTransactionType.REPAYMENT)"
                        + " group by l.branchId, t.type", Object[].class)
                .setParameter("t", tenantId).setParameter("d", date).getResultList()) {
            byBranch.computeIfAbsent((UUID) r[0], k -> new HashMap<>()).put(String.valueOf(r[1]).equals("DISBURSEMENT") ? "DISBURSED" : "REPAYMENTS", number(r[2]));
        }
        Map<String, BigDecimal> total = new HashMap<>();
        int rows = 0;
        for (Map.Entry<UUID, Map<String, BigDecimal>> b : byBranch.entrySet()) {
            for (Map.Entry<String, BigDecimal> m : b.getValue().entrySet()) {
                save(tenantId, date, b.getKey(), m.getKey(), m.getValue());
                total.merge(m.getKey(), m.getValue(), BigDecimal::add);
                rows++;
            }
        }
        for (String metric : METRICS) save(tenantId, date, null, metric, total.getOrDefault(metric, BigDecimal.ZERO));
        return rows + METRICS.size() + " figure(s) for " + byBranch.size() + " branch(es)";
    }

    /** A metric's history for trend charts (all branches together). */
    @Transactional(readOnly = true)
    public List<DailyMetric> history(String metric, LocalDate from, LocalDate to, AuthContext ctx) {
        return repository.findByTenantIdAndMetricAndBusinessDateBetweenOrderByBusinessDate(ctx.tenantId(), metric, from, to).stream()
                .filter(m -> m.getBranchId() == null).toList();
    }

    private void save(UUID tenantId, LocalDate date, UUID branchId, String metric, BigDecimal value) {
        DailyMetric m = new DailyMetric();
        m.setTenantId(tenantId);
        m.setBusinessDate(date);
        m.setBranchId(branchId);
        m.setMetric(metric);
        m.setValue(value);
        repository.save(m);
    }

    private static BigDecimal number(Object o) {
        return o == null ? BigDecimal.ZERO : o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }
}
