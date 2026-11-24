package tz.com.microfinace.reporting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.eod.services.EodService;
import tz.com.microfinace.fieldOps.dto.OrgUnitResponse;
import tz.com.microfinace.fieldOps.services.OrgUnitService;
import tz.com.microfinace.product.dto.ProductResponse;
import tz.com.microfinace.product.services.ProductService;
import tz.com.microfinace.reporting.dto.Dashboard;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dashboards and exports (FR-REP, KPI set 15.5). A read model: it queries the loan and savings tables directly with
 * aggregate, read-only queries rather than going through each package record by record. Large institutions will need
 * the reporting store (snapshots) instead of live queries.
 */
@Service
@RequiredArgsConstructor
public class ReportingService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String LOAN_ACTIVE = "tz.com.microfinace.loans.entities.LoanStatus.ACTIVE";
    private static final String T = "tz.com.microfinace.loans.entities.LoanTransactionType.";

    @PersistenceContext
    private EntityManager em;
    private final OrgUnitService orgUnitService;
    private final ProductService productService;
    private final UserService userService;
    private final EodService eodService;
    private final LedgerBalances ledgerBalances;
    private final TenantService tenantService;

    /** An active loan with its outstanding principal. */
    public record LoanRow(UUID id, String loanNo, UUID branchId, UUID officerId, UUID productId, UUID customerId, int dpd, BigDecimal principal,
                          LocalDate disbursedOn, BigDecimal outstanding) {
    }

    /** A loan transaction in a period. */
    public record LoanTxnRow(String type, BigDecimal amount, String channel, BigDecimal interest, BigDecimal fees, BigDecimal penalties,
                             LocalDate businessDate, String loanNo, UUID branchId, UUID officerId, UUID productId) {
    }

    public record SavingsRow(String accountNo, UUID branchId, UUID customerId, UUID productId, BigDecimal balance, String status, String currency) {
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(LocalDate from, LocalDate to, UUID branchId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to, start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) throw new AfriException("The start date is after the end date", ResponseEnum.VALIDATION_ERROR);

        List<LoanRow> loans = activeLoans(tenantId, branchId);
        BigDecimal gross = sum(loans, LoanRow::outstanding);
        BigDecimal par1 = sum(loans.stream().filter(l -> l.dpd() > 0).toList(), LoanRow::outstanding);
        BigDecimal par30 = sum(loans.stream().filter(l -> l.dpd() > 30).toList(), LoanRow::outstanding);
        BigDecimal par90 = sum(loans.stream().filter(l -> l.dpd() > 90).toList(), LoanRow::outstanding);
        Dashboard.Portfolio portfolio = new Dashboard.Portfolio(gross, loans.size(), (int) loans.stream().map(LoanRow::customerId).distinct().count(),
                pct(par1, gross), pct(par30, gross), pct(par90, gross), par90);

        List<LoanTxnRow> txns = loanTransactions(tenantId, branchId, start, end);
        List<LoanTxnRow> disbursed = txns.stream().filter(t -> t.type().equals("DISBURSEMENT")).toList();
        List<LoanTxnRow> repaid = txns.stream().filter(t -> !t.type().equals("DISBURSEMENT")).toList();
        BigDecimal collected = sum(repaid, LoanTxnRow::amount);
        BigDecimal due = dueInPeriod(tenantId, branchId, start, end);
        BigDecimal incomeCollected = repaid.stream().map(t -> t.interest().add(t.fees()).add(t.penalties())).reduce(BigDecimal.ZERO, BigDecimal::add);
        Dashboard.Collections collections = new Dashboard.Collections(collected, due, ratio(collected, due), incomeCollected);

        List<SavingsRow> savings = savingsAccounts(tenantId, branchId);
        List<Object[]> savingsTxns = savingsTransactions(tenantId, branchId, start, end);
        Dashboard.Flow deposits = flow(savingsTxns, "DEPOSIT"), withdrawals = flow(savingsTxns, "WITHDRAWAL");
        Dashboard.Savings savingsKpis = new Dashboard.Savings(savings.size(), (int) savings.stream().map(SavingsRow::customerId).distinct().count(),
                sum(savings, SavingsRow::balance), deposits, withdrawals);

        // Digital share: money in through mobile money or bank ÷ all money in (repayments and deposits)
        BigDecimal moneyIn = collected.add(deposits.amount());
        BigDecimal digitalIn = sum(repaid.stream().filter(t -> digital(t.channel())).toList(), LoanTxnRow::amount)
                .add(savingsTxns.stream().filter(r -> "DEPOSIT".equals(r[0].toString()) && digital(String.valueOf(r[2])))
                        .map(r -> (BigDecimal) r[1]).reduce(BigDecimal.ZERO, BigDecimal::add));

        // Provision coverage: loan-loss allowance (a credit balance) ÷ PAR 90
        BigDecimal allowance = ledgerBalances.balance(tenantId, eodService.getSettings(ctx).getAllowanceAccount(), branchId).negate();
        // Portfolio yield: interest, fees and penalties collected, annualised, ÷ gross portfolio
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        BigDecimal yield = gross.signum() == 0 ? BigDecimal.ZERO
                : incomeCollected.multiply(BigDecimal.valueOf(365)).divide(BigDecimal.valueOf(days), 10, RoundingMode.HALF_UP)
                .multiply(HUNDRED).divide(gross, 2, RoundingMode.HALF_UP);

        Map<UUID, String> branches = orgUnitService.getUnits(null, null, ctx).stream().collect(Collectors.toMap(OrgUnitResponse::getId, OrgUnitResponse::getName));
        Map<UUID, String> products = productService.getProducts(null, null, ctx).stream().collect(Collectors.toMap(ProductResponse::getId, ProductResponse::getName));
        Map<UUID, String> officers = new HashMap<>();
        loans.stream().map(LoanRow::officerId).distinct().forEach(id -> officers.put(id, officerName(id, ctx)));
        disbursed.stream().map(LoanTxnRow::officerId).filter(id -> !officers.containsKey(id)).distinct().forEach(id -> officers.put(id, officerName(id, ctx)));

        return new Dashboard(start, end, branchId, currency(tenantId), portfolio, new Dashboard.Flow(disbursed.size(), sum(disbursed, LoanTxnRow::amount)),
                collections, origination(tenantId, branchId, start, end), savingsKpis, pct(digitalIn, moneyIn), ratio(allowance, par90), yield,
                groups(loans, disbursed, List.of(), LoanRow::productId, LoanTxnRow::productId, null, products),
                groups(loans, disbursed, savings, LoanRow::branchId, LoanTxnRow::branchId, SavingsRow::branchId, branches),
                groups(loans, disbursed, List.of(), LoanRow::officerId, LoanTxnRow::officerId, null, officers));
    }

    // ---------------------------------------------------------------- queries

    public List<LoanRow> activeLoans(UUID tenantId, UUID branchId) {
        List<Object[]> rows = em.createQuery("select l.id, l.loanNo, l.branchId, l.officerId, l.productId, l.customerId, l.dpd, l.principal, l.disbursedOn,"
                        + " sum(i.principalDue - i.principalPaid) from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t"
                        + " and l.status = " + LOAN_ACTIVE + " and (:b is null or l.branchId = :b)"
                        + " group by l.id, l.loanNo, l.branchId, l.officerId, l.productId, l.customerId, l.dpd, l.principal, l.disbursedOn order by l.loanNo",
                Object[].class).setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        return rows.stream().map(r -> new LoanRow((UUID) r[0], (String) r[1], (UUID) r[2], (UUID) r[3], (UUID) r[4], (UUID) r[5], (Integer) r[6],
                (BigDecimal) r[7], (LocalDate) r[8], (BigDecimal) r[9])).toList();
    }

    public List<LoanTxnRow> loanTransactions(UUID tenantId, UUID branchId, LocalDate from, LocalDate to) {
        List<Object[]> rows = em.createQuery("select t.type, t.amount, t.channel, t.interestPart, t.feePart, t.penaltyPart, t.businessDate, l.loanNo,"
                        + " l.branchId, l.officerId, l.productId from LoanTransaction t, Loan l where t.loanId = l.id and l.tenantId = :t"
                        + " and t.businessDate between :f and :to and (:b is null or l.branchId = :b)"
                        + " and t.status <> tz.com.microfinace.loans.entities.LoanTransactionStatus.REVERSED"
                        + " and t.type in (" + T + "DISBURSEMENT, " + T + "REPAYMENT, " + T + "EARLY_SETTLEMENT) order by t.businessDate, t.createdAt",
                Object[].class).setParameter("t", tenantId).setParameter("b", branchId).setParameter("f", from).setParameter("to", to).getResultList();
        return rows.stream().map(r -> new LoanTxnRow(r[0].toString(), (BigDecimal) r[1], r[2] == null ? null : r[2].toString(), (BigDecimal) r[3],
                (BigDecimal) r[4], (BigDecimal) r[5], (LocalDate) r[6], (String) r[7], (UUID) r[8], (UUID) r[9], (UUID) r[10])).toList();
    }

    private BigDecimal dueInPeriod(UUID tenantId, UUID branchId, LocalDate from, LocalDate to) {
        return em.createQuery("select coalesce(sum(i.principalDue + i.interestDue + i.feeDue), 0) from LoanInstalment i, Loan l where i.loanId = l.id"
                        + " and l.tenantId = :t and i.dueDate between :f and :to and (:b is null or l.branchId = :b)", BigDecimal.class)
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("f", from).setParameter("to", to).getSingleResult();
    }

    private Dashboard.Origination origination(UUID tenantId, UUID branchId, LocalDate from, LocalDate to) {
        List<Object[]> rows = em.createQuery("select a.status, a.submittedAt, a.decidedAt from LoanApplication a where a.tenantId = :t"
                        + " and a.decidedAt >= :f and a.decidedAt < :to and (:b is null or a.branchId = :b)", Object[].class)
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("f", from.atStartOfDay()).setParameter("to", to.plusDays(1).atStartOfDay())
                .getResultList();
        int approved = (int) rows.stream().filter(r -> !"REJECTED".equals(r[0].toString())).count();
        List<Long> minutes = rows.stream().filter(r -> r[1] != null).map(r -> Duration.between((LocalDateTime) r[1], (LocalDateTime) r[2]).toMinutes()).sorted().toList();
        BigDecimal median = minutes.isEmpty() ? null : BigDecimal.valueOf(minutes.size() % 2 == 1 ? minutes.get(minutes.size() / 2)
                : (minutes.get(minutes.size() / 2 - 1) + minutes.get(minutes.size() / 2)) / 2.0).divide(BigDecimal.valueOf(60), 1, RoundingMode.HALF_UP);
        return new Dashboard.Origination(rows.size(), approved, pct(BigDecimal.valueOf(approved), BigDecimal.valueOf(rows.size())), median);
    }

    public List<SavingsRow> savingsAccounts(UUID tenantId, UUID branchId) {
        List<Object[]> rows = em.createQuery("select a.accountNo, a.branchId, a.customerId, a.productId, a.ledgerBalance, a.status, a.currency"
                        + " from SavingsAccount a where a.tenantId = :t and a.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED"
                        + " and (:b is null or a.branchId = :b) order by a.accountNo", Object[].class)
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        return rows.stream().map(r -> new SavingsRow((String) r[0], (UUID) r[1], (UUID) r[2], (UUID) r[3], (BigDecimal) r[4], r[5].toString(), (String) r[6])).toList();
    }

    /** [type, amount, channel] of posted customer deposits and withdrawals in the period (fees and reversed ones excluded). */
    private List<Object[]> savingsTransactions(UUID tenantId, UUID branchId, LocalDate from, LocalDate to) {
        return em.createQuery("select t.type, t.amount, t.channel from SavingsTransaction t, SavingsAccount a where t.accountId = a.id and a.tenantId = :t"
                        + " and t.businessDate between :f and :to and (:b is null or a.branchId = :b) and t.parentId is null"
                        + " and t.status = tz.com.microfinace.savings.entities.TransactionStatus.POSTED"
                        + " and t.type in (tz.com.microfinace.savings.entities.TransactionType.DEPOSIT, tz.com.microfinace.savings.entities.TransactionType.WITHDRAWAL)",
                Object[].class).setParameter("t", tenantId).setParameter("b", branchId).setParameter("f", from).setParameter("to", to).getResultList();
    }

    // ---------------------------------------------------------------- helpers

    private static List<Dashboard.Group> groups(List<LoanRow> loans, List<LoanTxnRow> disbursed, List<SavingsRow> savings,
                                                Function<LoanRow, UUID> loanKey, Function<LoanTxnRow, UUID> txnKey, Function<SavingsRow, UUID> savingsKey,
                                                Map<UUID, String> names) {
        Set<UUID> keys = new LinkedHashSet<>();
        loans.forEach(l -> keys.add(loanKey.apply(l)));
        disbursed.forEach(t -> keys.add(txnKey.apply(t)));
        if (savingsKey != null) savings.forEach(s -> keys.add(savingsKey.apply(s)));
        List<Dashboard.Group> out = new ArrayList<>();
        for (UUID k : keys) {
            List<LoanRow> in = loans.stream().filter(l -> k.equals(loanKey.apply(l))).toList();
            List<LoanTxnRow> d = disbursed.stream().filter(t -> k.equals(txnKey.apply(t))).toList();
            BigDecimal gross = sum(in, LoanRow::outstanding);
            out.add(new Dashboard.Group(k, names.getOrDefault(k, k.toString()), gross, (int) in.stream().map(LoanRow::customerId).distinct().count(),
                    pct(sum(in.stream().filter(l -> l.dpd() > 30).toList(), LoanRow::outstanding), gross), d.size(), sum(d, LoanTxnRow::amount),
                    savingsKey == null ? null : sum(savings.stream().filter(s -> k.equals(savingsKey.apply(s))).toList(), SavingsRow::balance)));
        }
        out.sort(Comparator.comparing(Dashboard.Group::grossPortfolio).reversed());
        return out;
    }

    private static Dashboard.Flow flow(List<Object[]> rows, String type) {
        List<Object[]> in = rows.stream().filter(r -> type.equals(r[0].toString())).toList();
        return new Dashboard.Flow(in.size(), in.stream().map(r -> (BigDecimal) r[1]).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private String officerName(UUID id, AuthContext ctx) {
        try {
            return userService.getUser(id, ctx).getName();
        } catch (Exception e) {
            return id.toString();
        }
    }

    private String currency(UUID tenantId) {
        try {
            return tenantService.getSettings(tenantId).getBaseCurrency();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean digital(String channel) {
        return "MOBILE_MONEY".equals(channel) || "BANK".equals(channel);
    }

    static <R> BigDecimal sum(List<R> rows, Function<R, BigDecimal> value) {
        return rows.stream().map(value).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal pct(BigDecimal part, BigDecimal whole) {
        return whole == null || whole.signum() == 0 ? BigDecimal.ZERO : part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    /** A ratio with no meaning when there is nothing to divide by (nothing due, no PAR 90): null rather than a misleading 0%. */
    private static BigDecimal ratio(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? null : pct(part, whole);
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Reports are per institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }
}
