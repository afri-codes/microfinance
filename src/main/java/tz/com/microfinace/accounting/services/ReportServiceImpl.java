package tz.com.microfinace.accounting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.dto.AccountStatement;
import tz.com.microfinace.accounting.dto.FinancialStatement;
import tz.com.microfinace.accounting.dto.TrialBalance;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.AccountTotals;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.auth.services.AuthContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static tz.com.microfinace.accounting.services.ChartServiceImpl.BEGINNING;
import static tz.com.microfinace.accounting.services.ChartServiceImpl.requireTenant;

@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {
    private static final Set<JournalSource> ALL = EnumSet.allOf(JournalSource.class);
    private static final Set<JournalSource> BEFORE_CLOSING = EnumSet.complementOf(EnumSet.of(JournalSource.YEAR_END));

    private final GlAccountRepository accountRepository;
    private final JournalLineRepository lineRepository;
    private final Ledger ledger;
    private final BookSettingsService bookSettings;

    @Override
    @Transactional(readOnly = true)
    public TrialBalance trialBalance(LocalDate asOf, UUID orgUnitId, Book book, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate date = asOf == null ? LocalDate.now() : asOf;
        Map<UUID, GlAccount> accounts = accounts(tenantId);
        List<TrialBalance.Row> rows = new ArrayList<>();
        BigDecimal debit = BigDecimal.ZERO, credit = BigDecimal.ZERO;
        for (Map.Entry<UUID, BigDecimal> e : netByAccount(lineRepository.totals(tenantId, BEGINNING, date, ALL, orgUnitId, bookSettings.view(tenantId, book)), accounts).entrySet()) {
            GlAccount a = accounts.get(e.getKey());
            BigDecimal net = e.getValue();
            if (net.signum() == 0) continue;
            BigDecimal dr = net.signum() > 0 ? net : BigDecimal.ZERO, cr = net.signum() < 0 ? net.negate() : BigDecimal.ZERO;
            rows.add(new TrialBalance.Row(a.getCode(), a.getName(), a.getType(), dr, cr));
            debit = debit.add(dr);
            credit = credit.add(cr);
        }
        return new TrialBalance(date, orgUnitId, ledger.baseCurrency(tenantId), rows, debit, credit, debit.compareTo(credit) == 0);
    }

    @Override
    @Transactional(readOnly = true)
    public AccountStatement accountStatement(String accountCode, LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        GlAccount account = accountRepository.findByTenantIdAndCodeIgnoreCase(tenantId, accountCode == null ? "" : accountCode.trim())
                .orElseThrow(() -> new AfriException("Account " + accountCode + " not found", ResponseEnum.NOT_FOUND));
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) {
            throw new AfriException("The start date is after the end date", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal opening = lineRepository.totals(tenantId, BEGINNING, start.minusDays(1), ALL, orgUnitId, bookSettings.view(tenantId, book)).stream()
                .filter(t -> t.accountId().equals(account.getId())).map(AccountTotals::net).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<AccountStatement.Line> lines = new ArrayList<>();
        BigDecimal balance = opening;
        for (Object[] row : lineRepository.statementLines(tenantId, account.getId(), start, end, orgUnitId, bookSettings.view(tenantId, book))) {
            JournalLine l = (JournalLine) row[0];
            JournalEntry e = (JournalEntry) row[1];
            // in the base currency, like every report (foreign-currency lines at their base equivalent)
            balance = balance.add(l.getBaseDebit()).subtract(l.getBaseCredit());
            lines.add(new AccountStatement.Line(l.getBusinessDate(), e.getEntryNo(), l.getNarration() != null ? l.getNarration() : e.getDescription(),
                    l.getOrgUnitId(), l.getBaseDebit(), l.getBaseCredit(), balance));
        }
        return new AccountStatement(account.getCode(), account.getName(), orgUnitId, start, end, opening, lines, balance);
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialStatement balanceSheet(LocalDate asOf, UUID orgUnitId, Book book, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate date = asOf == null ? LocalDate.now() : asOf;
        Map<UUID, GlAccount> accounts = accounts(tenantId);
        Map<UUID, BigDecimal> net = netByAccount(lineRepository.totals(tenantId, BEGINNING, date, ALL, orgUnitId, bookSettings.view(tenantId, book)), accounts);
        FinancialStatement.Section assets = section("Assets", AccountType.ASSET, net, accounts);
        FinancialStatement.Section liabilities = section("Liabilities", AccountType.LIABILITY, net, accounts);
        FinancialStatement.Section equity = section("Equity", AccountType.EQUITY, net, accounts);
        // Income and expenses not yet closed to retained earnings belong to equity as the current result
        BigDecimal currentEarnings = net.entrySet().stream().filter(e -> accounts.get(e.getKey()).getType().profitAndLoss())
                .map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
        if (currentEarnings.signum() != 0) {
            equity.getRows().add(new FinancialStatement.Row(null, "Current earnings (not yet closed)", currentEarnings));
            equity.setTotal(equity.getTotal().add(currentEarnings));
        }
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        totals.put("totalAssets", assets.getTotal());
        totals.put("totalLiabilities", liabilities.getTotal());
        totals.put("totalEquity", equity.getTotal());
        totals.put("totalLiabilitiesAndEquity", liabilities.getTotal().add(equity.getTotal()));
        totals.put("difference", assets.getTotal().subtract(liabilities.getTotal()).subtract(equity.getTotal()));
        return new FinancialStatement("BALANCE_SHEET", null, date, orgUnitId, ledger.baseCurrency(tenantId),
                List.of(assets, liabilities, equity), totals);
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialStatement incomeStatement(LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfYear(1) : from;
        if (start.isAfter(end)) {
            throw new AfriException("The start date is after the end date", ResponseEnum.VALIDATION_ERROR);
        }
        Map<UUID, GlAccount> accounts = accounts(tenantId);
        Map<UUID, BigDecimal> net = netByAccount(lineRepository.totals(tenantId, start, end, BEFORE_CLOSING, orgUnitId, bookSettings.view(tenantId, book)), accounts);
        FinancialStatement.Section income = section("Income", AccountType.INCOME, net, accounts);
        FinancialStatement.Section expenses = section("Expenses", AccountType.EXPENSE, net, accounts);
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        totals.put("totalIncome", income.getTotal());
        totals.put("totalExpenses", expenses.getTotal());
        totals.put("netProfit", income.getTotal().subtract(expenses.getTotal()));
        return new FinancialStatement("INCOME_STATEMENT", start, end, orgUnitId, ledger.baseCurrency(tenantId), List.of(income, expenses), totals);
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialStatement cashFlow(LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfYear(1) : from;
        if (start.isAfter(end)) throw new AfriException("The start date is after the end date", ResponseEnum.VALIDATION_ERROR);
        Map<UUID, GlAccount> accounts = accounts(tenantId);
        Set<Book> view = bookSettings.view(tenantId, book);
        // movements of the period without the year-end closing (profit is counted once, from income and expenses)
        Map<UUID, BigDecimal> moved = netByAccount(lineRepository.totals(tenantId, start, end, BEFORE_CLOSING, orgUnitId, view), accounts);
        BigDecimal openingCash = cash(netByAccount(lineRepository.totals(tenantId, BEGINNING, start.minusDays(1), ALL, orgUnitId, view), accounts), accounts);
        BigDecimal closingCash = cash(netByAccount(lineRepository.totals(tenantId, BEGINNING, end, ALL, orgUnitId, view), accounts), accounts);

        BigDecimal profit = moved.entrySet().stream().filter(e -> accounts.get(e.getKey()).getType().profitAndLoss()).map(Map.Entry::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add).negate();
        List<FinancialStatement.Row> operating = new ArrayList<>(), investing = new ArrayList<>(), financing = new ArrayList<>();
        operating.add(new FinancialStatement.Row(null, "Profit for the period", profit));
        for (Map.Entry<UUID, BigDecimal> e : moved.entrySet()) {
            GlAccount a = accounts.get(e.getKey());
            if (a.getType().profitAndLoss() || e.getValue().signum() == 0 || under(a, CASH_AND_EQUIVALENTS, accounts)) continue;
            // a rise in an asset uses cash, a rise in a liability or equity provides it: the cash effect is minus the debit movement
            FinancialStatement.Row row = new FinancialStatement.Row(a.getCode(), "Change in " + a.getName(), e.getValue().negate());
            if (under(a, PROPERTY_AND_EQUIPMENT, accounts) && !a.getCode().equals(ACCUMULATED_DEPRECIATION)) investing.add(row);
            else if (under(a, BORROWINGS, accounts) || (a.getType() == AccountType.EQUITY)) financing.add(row);
            else operating.add(row);
        }
        FinancialStatement.Section op = new FinancialStatement.Section("Operating activities", operating, sum(operating));
        FinancialStatement.Section inv = new FinancialStatement.Section("Investing activities", investing, sum(investing));
        FinancialStatement.Section fin = new FinancialStatement.Section("Financing activities", financing, sum(financing));
        BigDecimal netChange = op.getTotal().add(inv.getTotal()).add(fin.getTotal());
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        totals.put("netCashFromOperating", op.getTotal());
        totals.put("netCashFromInvesting", inv.getTotal());
        totals.put("netCashFromFinancing", fin.getTotal());
        totals.put("netChangeInCash", netChange);
        totals.put("openingCash", openingCash);
        totals.put("closingCash", closingCash);
        totals.put("difference", openingCash.add(netChange).subtract(closingCash));
        return new FinancialStatement("CASH_FLOW", start, end, orgUnitId, ledger.baseCurrency(tenantId), List.of(op, inv, fin), totals);
    }

    static final String CASH_AND_EQUIVALENTS = "1100", PROPERTY_AND_EQUIPMENT = "1400", ACCUMULATED_DEPRECIATION = "1490", BORROWINGS = "2800";

    private static BigDecimal cash(Map<UUID, BigDecimal> net, Map<UUID, GlAccount> accounts) {
        return net.entrySet().stream().filter(e -> under(accounts.get(e.getKey()), CASH_AND_EQUIVALENTS, accounts)).map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The account is the header with that code or sits below it. */
    static boolean under(GlAccount a, String headerCode, Map<UUID, GlAccount> accounts) {
        for (GlAccount x = a; x != null; x = x.getParentId() == null ? null : accounts.get(x.getParentId())) {
            if (headerCode.equals(x.getCode())) return true;
        }
        return false;
    }

    private static BigDecimal sum(List<FinancialStatement.Row> rows) {
        return rows.stream().map(FinancialStatement.Row::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Rows in the type's normal direction: debit-normal types show debit minus credit, the others credit minus debit. */
    private static FinancialStatement.Section section(String name, AccountType type, Map<UUID, BigDecimal> net, Map<UUID, GlAccount> accounts) {
        List<FinancialStatement.Row> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<UUID, BigDecimal> e : net.entrySet()) {
            GlAccount a = accounts.get(e.getKey());
            if (a.getType() != type || e.getValue().signum() == 0) continue;
            BigDecimal amount = type.debitNormal() ? e.getValue() : e.getValue().negate();
            rows.add(new FinancialStatement.Row(a.getCode(), a.getName(), amount));
            total = total.add(amount);
        }
        return new FinancialStatement.Section(name, rows, total);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountNet> balances(UUID tenantId, LocalDate from, LocalDate to, Book book) {
        Map<UUID, GlAccount> accounts = accounts(tenantId);
        List<AccountTotals> totals = from == null ? lineRepository.totals(tenantId, BEGINNING, to, ALL, null, bookSettings.view(tenantId, book))
                : lineRepository.totals(tenantId, from, to, BEFORE_CLOSING, null, bookSettings.view(tenantId, book));
        List<AccountNet> out = new ArrayList<>();
        netByAccount(totals, accounts).forEach((id, net) -> {
            GlAccount a = accounts.get(id);
            if (net.signum() != 0) out.add(new AccountNet(a.getCode(), a.getName(), a.getType(), net));
        });
        return out;
    }

    @Override
    public String baseCurrency(UUID tenantId) {
        return ledger.baseCurrency(tenantId);
    }

    /** Debit minus credit per account (all branches and currencies of the selection), ordered by account code. */
    private static Map<UUID, BigDecimal> netByAccount(List<AccountTotals> totals, Map<UUID, GlAccount> accounts) {
        Map<UUID, BigDecimal> net = new TreeMap<>(Comparator.comparing((UUID id) -> accounts.get(id).getCode()));
        totals.forEach(t -> net.merge(t.accountId(), t.net(), BigDecimal::add));
        return net;
    }

    private Map<UUID, GlAccount> accounts(UUID tenantId) {
        return accountRepository.findByTenantIdOrderByCode(tenantId).stream().collect(Collectors.toMap(GlAccount::getId, Function.identity()));
    }
}
