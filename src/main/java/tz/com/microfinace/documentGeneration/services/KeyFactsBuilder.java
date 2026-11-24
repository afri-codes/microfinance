package tz.com.microfinace.documentGeneration.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.documentGeneration.dto.KeyFacts;
import tz.com.microfinace.loans.services.LoanOffers;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ScheduleCalculator;
import tz.com.microfinace.tenant.dto.TenantResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Builds the key facts of an approved application in English or Swahili (FR-LON-11, BP-64). */
@Component
@RequiredArgsConstructor
public class KeyFactsBuilder {

    public KeyFacts build(String offerNo, LoanOffers.Terms t, CustomerContactView customer, TenantResponse tenant, String language,
                          LocalDate today) {
        boolean sw = "sw".equals(language);
        ScheduleCalculator.Schedule s = t.schedule();
        List<KeyFacts.Row> rows = s.lines().stream().map(l -> new KeyFacts.Row(l.number(), l.dueDate(), l.principal(), l.interest(), l.fees(), l.total(),
                l.balanceAfter())).toList();
        List<KeyFacts.Fee> fees = new ArrayList<>();
        for (ScheduleCalculator.FeeCharge c : s.feeCharges()) {
            fees.add(new KeyFacts.Fee(c.code(), when(c.chargeTime(), sw), c.total()));
        }
        List<String> penalties = new ArrayList<>();
        String islamic = t.version().getSharia() == null || t.version().getSharia().getContractType() == null ? null : t.version().getSharia().getContractType().name();
        for (ProductPenalty p : Optional.ofNullable(t.version().getPenalties()).orElse(List.of())) {
            // BP-67: late charges on Islamic financing are given to charity, never kept as income
            penalties.add(penalty(p, t.currency(), sw) + (islamic == null ? "" : sw ? " (hupewa misaada, si mapato ya taasisi)" : " (given to charity, not kept by the institution)"));
        }
        BigDecimal instalment = s.lines().stream().map(ScheduleCalculator.Line::total).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        PrepaymentBehaviour pre = t.version().getPrepaymentBehaviour();
        String early = sw ? "Unaweza kulipa mapema wakati wowote; riba inahesabiwa hadi siku ya malipo"
                + (pre == PrepaymentBehaviour.REDUCE_TENURE ? " na malipo ya ziada yanapunguza muda wa mkopo." : " na malipo ya ziada yanapunguza marejesho.")
                : "You may repay early at any time; interest runs to the day you pay"
                + (pre == PrepaymentBehaviour.REDUCE_TENURE ? " and extra payments shorten the loan." : " and extra payments lower your instalments.");
        if (islamic != null) {
            early = sw ? "Unaweza kulipa mapema wakati wowote; " + ("MURABAHA".equals(islamic) ? "bei ya mauzo haibadiliki, ila taasisi inaweza kukupa punguzo (ibra')" : "unalipa kiasi ulichopokea tu")
                    : "You may pay early at any time; " + ("MURABAHA".equals(islamic) ? "the sale price does not change, but the institution may give you a rebate (ibra')" : "you repay only what you received");
        }
        // a top-up pays off the old loan first (BP-25); a cooling-off period lets the borrower cancel without penalty (BP-65)
        BigDecimal payoff = t.refinancePayoff() == null ? BigDecimal.ZERO : t.refinancePayoff();
        String refinance = payoff.signum() == 0 ? null : sw
                ? "Mkopo huu unalipa kwanza mkopo " + t.refinancesLoanNo() + " (" + t.currency() + " " + String.format("%,.2f", payoff) + " leo); kiasi kinachobaki ndicho utakachopokea."
                : "This loan first pays off loan " + t.refinancesLoanNo() + " (" + t.currency() + " " + String.format("%,.2f", payoff) + " today); you receive the rest.";
        String coolingOff = t.coolingOffDays() <= 0 ? null : islamic != null ? (sw
                ? "Unaweza kuughairi ndani ya siku " + t.coolingOffDays() + " kwa kurudisha gharama; hakuna faida inayotozwa kwa siku ulizotumia, bila adhabu; ada inarudishwa."
                : "You may cancel within " + t.coolingOffDays() + " days by paying back the cost; no profit is charged for the days used, no penalty; fees are refunded.")
                : sw
                ? "Unaweza kuughairi mkopo ndani ya siku " + t.coolingOffDays() + " baada ya kuupokea: rudisha kiasi ulichopokea pamoja na riba ya siku ulizotumia, bila adhabu; ada inarudishwa."
                : "You may cancel within " + t.coolingOffDays() + " days of payout: return what you received plus interest for the days used, with no penalty; fees are refunded.";
        return new KeyFacts(sw ? "sw" : "en", offerNo, t.applicationNo(), today, t.offerExpiresOn(), tenant.getLegalName(), tenant.getContactPhone(),
                tenant.getContactEmail(), customer.displayName(), customer.customerNo(), t.version().getProductName(), t.purpose(), t.currency(), t.amount(),
                t.netReceived(), t.rate(), method(t.version().getLoanTerms().getInterestMethod(), sw), s.apr(), s.totalInterest(), s.totalFees(),
                s.totalPayable(), s.lines().size(), frequency(rows, sw), instalment,
                rows.isEmpty() ? null : rows.get(0).dueDate(), rows.isEmpty() ? null : rows.get(rows.size() - 1).dueDate(), rows, fees, penalties, early,
                payoff.signum() == 0 ? null : payoff, refinance, coolingOff, islamic);
    }

    /** Named from the gap between the first two due dates, so it is the application's own frequency. */
    private static String frequency(List<KeyFacts.Row> rows, boolean sw) {
        if (rows.size() < 2) return sw ? "Mara moja" : "Once";
        long days = java.time.temporal.ChronoUnit.DAYS.between(rows.get(0).dueDate(), rows.get(1).dueDate());
        if (days <= 7) return sw ? "Kila wiki" : "Weekly";
        if (days <= 15) return sw ? "Kila wiki mbili" : "Every two weeks";
        if (days <= 31) return sw ? "Kila mwezi" : "Monthly";
        return sw ? "Kila miezi " + Math.round(days / 30.0) : "Every " + Math.round(days / 30.0) + " months";
    }

    private static String method(InterestMethod m, boolean sw) {
        if (m == null) return "";
        Map<InterestMethod, String[]> names = Map.of(
                InterestMethod.FLAT, new String[]{"Flat (on the original amount)", "Riba bapa (kwa kiasi cha awali)"},
                InterestMethod.DECLINING_EQUAL_INSTALMENT, new String[]{"Declining balance, equal instalments", "Salio linalopungua, marejesho sawa"},
                InterestMethod.DECLINING_EQUAL_PRINCIPAL, new String[]{"Declining balance, equal principal", "Salio linalopungua, mtaji sawa"});
        String[] n = names.get(m);
        return n == null ? m.name() : n[sw ? 1 : 0];
    }

    private static String when(FeeChargeTime t, boolean sw) {
        return switch (t) {
            case UPFRONT -> sw ? "Kabla ya kupokea mkopo" : "Before payout";
            case DEDUCTED_AT_DISBURSEMENT -> sw ? "Inakatwa kwenye mkopo" : "Taken from the loan at payout";
            case SPREAD_OVER_INSTALMENTS -> sw ? "Imegawanywa kwenye marejesho" : "Spread over the instalments";
            case ON_EVENT -> sw ? "Inapotokea" : "When it applies";
            case MONTHLY -> sw ? "Kila mwezi" : "Monthly";
        };
    }

    static String penalty(ProductPenalty p, String currency, boolean sw) {
        int starts = Optional.ofNullable(p.getTriggerDpd()).orElse(0) + Optional.ofNullable(p.getGraceDays()).orElse(0);
        String value = p.getValue().stripTrailingZeros().toPlainString();
        String amount = switch (p.getBasis()) {
            case FLAT -> currency + " " + value;
            case PERCENT_OF_OVERDUE -> value + (sw ? "% ya kiasi kilichochelewa" : "% of the overdue amount");
            case PERCENT_PER_DAY -> value + (sw ? "% ya kiasi kilichochelewa kwa siku" : "% of the overdue amount per day");
        };
        String often = switch (p.getFrequency()) {
            case ONCE -> sw ? "mara moja" : "once";
            case DAILY -> sw ? "kila siku" : "every day";
            case WEEKLY -> sw ? "kila wiki" : "every week";
            case MONTHLY -> sw ? "kila mwezi" : "every month";
        };
        String cap = p.getCap() == null ? "" : sw ? ", isiyozidi " + currency + " " + p.getCap().stripTrailingZeros().toPlainString() + " kwa rejesho"
                : ", at most " + currency + " " + p.getCap().stripTrailingZeros().toPlainString() + " per instalment";
        return sw ? "Rejesho likichelewa zaidi ya siku " + starts + ": " + amount + ", " + often + cap
                : "Instalment more than " + starts + " days late: " + amount + ", " + often + cap;
    }
}
