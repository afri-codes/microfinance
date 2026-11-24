package tz.com.microfinace.consolidation.services;

import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.ReportService.AccountNet;
import tz.com.microfinace.consolidation.entities.IcAccount;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Translation and consolidation arithmetic (BP-56 step 4, IAS 21 and IFRS 10), on debit-positive nets in the group
 * currency: assets and liabilities at the closing rate, income and expenses at the average rate, equity at the
 * historical rate; what does not balance is the translation reserve.
 */
public final class ConsolidationMath {
    public static final String CTA = "G-CTA", IC_DIFF = "G-ICDIFF", IC_DIFF_PL = "G-ICDIFF-PL", GOODWILL = "G-GOODWILL", BARGAIN = "G-BARGAIN",
            NCI = "G-NCI", NCI_TRANSFER = "G-NCI-TRANSFER", RETAINED = "3200";
    static final Map<String, String[]> SYNTHETIC = Map.of(
            CTA, new String[]{"Foreign currency translation reserve", "EQUITY"},
            IC_DIFF, new String[]{"Unreconciled inter-company balances", "ASSET"},
            IC_DIFF_PL, new String[]{"Unreconciled inter-company income and charges", "EXPENSE"},
            GOODWILL, new String[]{"Goodwill on consolidation", "ASSET"},
            BARGAIN, new String[]{"Gain on bargain purchase", "INCOME"},
            NCI, new String[]{"Non-controlling interests", "EQUITY"},
            NCI_TRANSFER, new String[]{"Share of equity of non-controlling interests", "EQUITY"});

    private ConsolidationMath() {
    }

    /** One account's amount; debit positive. */
    public record Net(String code, String name, AccountType type, BigDecimal amount) {
    }

    /**
     * @param ownership  0 to 1
     * @param closing    1 base = closing group currency at the period end
     * @param average    the average rate over the year to date
     * @param equityRate the historical rate for equity
     * @param cumulative every account's balance at the period end; ytd the income and expense of the year to date
     */
    public record MemberInput(UUID tenantId, String code, String currency, BigDecimal ownership, BigDecimal closing, BigDecimal average, BigDecimal equityRate,
                              List<AccountNet> cumulative, List<AccountNet> ytd) {
    }

    /** profit is credit positive; netAssets the equity including this year's result and the translation reserve. */
    public record Translated(UUID tenantId, String code, Map<String, Net> rows, BigDecimal cta, BigDecimal profit, BigDecimal netAssets) {
    }

    public record ElimLine(UUID tenantId, String accountCode, String name, AccountType type, BigDecimal debit, BigDecimal credit) {
    }

    public static Translated translate(MemberInput m) {
        Map<String, Net> rows = new TreeMap<>();
        BigDecimal priorResult = BigDecimal.ZERO; // income and expense of earlier years not yet closed to retained earnings, in base
        for (AccountNet a : m.cumulative()) {
            if (a.type().profitAndLoss()) {
                priorResult = priorResult.add(a.net());
                continue;
            }
            BigDecimal rate = a.type() == AccountType.EQUITY ? m.equityRate() : m.closing();
            add(rows, a.code(), a.name(), a.type(), a.net().multiply(rate));
        }
        BigDecimal profit = BigDecimal.ZERO;
        for (AccountNet a : m.ytd()) {
            if (!a.type().profitAndLoss()) continue;
            priorResult = priorResult.subtract(a.net());
            BigDecimal v = a.net().multiply(m.average());
            add(rows, a.code(), a.name(), a.type(), v);
            profit = profit.subtract(v);
        }
        if (priorResult.signum() != 0) add(rows, RETAINED, "Retained earnings", AccountType.EQUITY, priorResult.multiply(m.equityRate()));
        rows.replaceAll((k, n) -> new Net(n.code(), n.name(), n.type(), round(n.amount())));
        BigDecimal sum = rows.values().stream().map(Net::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cta = sum.negate();
        if (cta.signum() != 0) add(rows, CTA, SYNTHETIC.get(CTA)[0], AccountType.EQUITY, cta);
        BigDecimal equity = rows.values().stream().filter(n -> n.type() == AccountType.EQUITY).map(Net::amount).reduce(BigDecimal.ZERO, BigDecimal::add)
                .negate().add(round(profit));
        return new Translated(m.tenantId(), m.code(), rows, cta, round(profit), equity);
    }

    /** The translated net of an entity's mapped accounts of a kind with one counterparty. */
    public static BigDecimal mapped(Translated t, List<IcAccount> map, IcAccount.Kind kind, UUID counterparty) {
        return accounts(t, map, kind, counterparty).stream().map(Net::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static List<Net> accounts(Translated t, List<IcAccount> map, IcAccount.Kind kind, UUID counterparty) {
        List<Net> out = new ArrayList<>();
        for (IcAccount a : map) {
            if (!a.getTenantId().equals(t.tenantId()) || a.getKind() != kind || !a.getCounterpartyTenantId().equals(counterparty)) continue;
            Net n = t.rows().get(a.getAccountCode());
            if (n != null) out.add(n);
        }
        return out;
    }

    /** Lines that take each account to zero; what is left goes to the given row (accepted differences, goodwill). */
    public static List<ElimLine> clear(Map<UUID, List<Net>> byTenant, BigDecimal share, String rest, UUID restTenant) {
        List<ElimLine> lines = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<UUID, List<Net>> e : byTenant.entrySet()) {
            for (Net n : e.getValue()) {
                BigDecimal v = round(n.amount().multiply(share)).negate();
                if (v.signum() == 0) continue;
                lines.add(line(e.getKey(), n.code(), n.name(), n.type(), v));
                sum = sum.add(v);
            }
        }
        if (sum.signum() != 0) {
            String[] s = SYNTHETIC.get(rest);
            lines.add(line(restTenant, rest, s[0], AccountType.valueOf(s[1]), sum.negate()));
        }
        return lines;
    }

    public static ElimLine line(UUID tenantId, String code, String name, AccountType type, BigDecimal debitPositive) {
        return debitPositive.signum() >= 0 ? new ElimLine(tenantId, code, name, type, debitPositive, BigDecimal.ZERO)
                : new ElimLine(tenantId, code, name, type, BigDecimal.ZERO, debitPositive.negate());
    }

    static void add(Map<String, Net> rows, String code, String name, AccountType type, BigDecimal v) {
        rows.merge(code, new Net(code, name, type, v), (a, b) -> new Net(a.code(), a.name(), a.type(), a.amount().add(b.amount())));
    }

    public static BigDecimal round(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
