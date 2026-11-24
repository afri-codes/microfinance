package tz.com.microfinace.riskScoring.services;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.*;

/**
 * Points scorecard (BP-18 step 6): each characteristic's value falls in a bin worth points; base plus points is the
 * score, banded A-E by cut-offs. Characteristics losing most points against their best bin give the reason codes
 * (BP-63), in plain English and Swahili. No storage, so it can be checked on its own.
 */
public final class ScoringModel {
    private static final MathContext MC = MathContext.DECIMAL64;

    private ScoringModel() {
    }

    /** from inclusive, to exclusive; null = open-ended. missing: the bin for an unknown value. */
    public record Bin(BigDecimal from, BigDecimal to, boolean missing, int points) {
        boolean holds(BigDecimal v) {
            if (v == null) return missing;
            if (missing) return false;
            return (from == null || v.compareTo(from) >= 0) && (to == null || v.compareTo(to) < 0);
        }
    }

    /** missingReasonCode: the reason when the value is unknown (e.g. no bureau file); null = no reason then. */
    public record Characteristic(String code, String reasonCode, String missingReasonCode, List<Bin> bins) {
        int best() {
            return bins.stream().mapToInt(Bin::points).max().orElse(0);
        }
    }

    /** Lowest score of each band: A >= a, B >= b, C >= c, D >= d, E below d. */
    public record Cutoffs(int a, int b, int c, int d) {
    }

    /**
     * @param autoReject      band E is declined without a person (with an adverse-action notice and the right to a review)
     * @param autoRecommend   bands A and B (B up to bShareOfMaxPercent of the product maximum) skip the analyst
     * @param nearCutoffPoints scores this close to a decision cut-off go to a person (BP-63 edge cases)
     */
    public record Config(int basePoints, List<Characteristic> characteristics, Cutoffs cutoffs, boolean autoReject, boolean autoRecommend,
                         int bShareOfMaxPercent, int nearCutoffPoints) {
    }

    public record Points(String code, BigDecimal value, int points, int best) {
    }

    public record Reason(String code, String en, String sw) {
    }

    public record Score(int score, String band, List<Points> points, List<Reason> reasons) {
    }

    public static Score score(Config c, Map<String, BigDecimal> values) {
        int score = c.basePoints();
        List<Points> points = new ArrayList<>();
        for (Characteristic ch : c.characteristics()) {
            BigDecimal v = values.get(ch.code());
            int p = ch.bins().stream().filter(b -> b.holds(v)).findFirst().map(Bin::points).orElse(0);
            score += p;
            points.add(new Points(ch.code(), v, p, ch.best()));
        }
        // the largest shortfalls against each characteristic's best, at most four, and only real shortfalls
        Map<String, Characteristic> byCode = new HashMap<>();
        c.characteristics().forEach(ch -> byCode.put(ch.code(), ch));
        List<Reason> reasons = points.stream().filter(p -> p.best() - p.points() >= 15)
                .sorted(Comparator.comparingInt((Points p) -> p.points() - p.best()))
                .map(p -> p.value() == null ? byCode.get(p.code()).missingReasonCode() : byCode.get(p.code()).reasonCode())
                .filter(Objects::nonNull).distinct().limit(4)
                .map(code -> REASONS.getOrDefault(code, new Reason(code, code, code))).toList();
        return new Score(score, band(c.cutoffs(), score), points, reasons);
    }

    public static String band(Cutoffs k, int score) {
        return score >= k.a() ? "A" : score >= k.b() ? "B" : score >= k.c() ? "C" : score >= k.d() ? "D" : "E";
    }

    /**
     * The largest instalment the customer can carry (a month): the lower of the instalment-to-net-income cap and what
     * the debt-service limit leaves after current debts; and the amount it repays at the loan's rate and tenure.
     */
    public static BigDecimal[] affordability(BigDecimal income, BigDecimal expenses, BigDecimal ownMonthly, BigDecimal otherMonthly, BigDecimal instalmentCapPercent,
                                             BigDecimal debtServicePercent, BigDecimal annualRatePercent, int tenure, int periodsPerYear) {
        if (income == null || income.signum() <= 0) return new BigDecimal[]{null, null};
        BigDecimal net = income.subtract(expenses == null ? BigDecimal.ZERO : expenses).max(BigDecimal.ZERO);
        BigDecimal byInstalment = net.multiply(instalmentCapPercent, MC).divide(BigDecimal.valueOf(100), MC);
        BigDecimal byDebt = income.multiply(debtServicePercent, MC).divide(BigDecimal.valueOf(100), MC).subtract(ownMonthly).subtract(otherMonthly);
        BigDecimal monthly = byInstalment.min(byDebt).max(BigDecimal.ZERO);
        BigDecimal perPeriod = monthly.multiply(BigDecimal.valueOf(12), MC).divide(BigDecimal.valueOf(periodsPerYear), MC);
        BigDecimal r = annualRatePercent == null ? BigDecimal.ZERO : annualRatePercent.divide(BigDecimal.valueOf(100L * periodsPerYear), MC);
        BigDecimal amount;
        if (r.signum() == 0) {
            amount = perPeriod.multiply(BigDecimal.valueOf(tenure), MC);
        } else { // present value of the instalments: P = A (1 - (1+r)^-n) / r
            double pv = perPeriod.doubleValue() * (1 - Math.pow(1 + r.doubleValue(), -tenure)) / r.doubleValue();
            amount = BigDecimal.valueOf(pv);
        }
        return new BigDecimal[]{monthly.setScale(2, RoundingMode.HALF_UP), amount.setScale(0, RoundingMode.DOWN)};
    }

    public static final Map<String, Reason> REASONS = Map.ofEntries(
            reason("FIRST_LOAN", "This would be your first loan with us", "Huu ungekuwa mkopo wako wa kwanza kwetu"),
            reason("SHORT_HISTORY", "You have borrowed from us only a few times", "Umekopa kwetu mara chache tu"),
            reason("FEW_REPAID", "You have repaid few loans with us so far", "Umerejesha mikopo michache kwetu hadi sasa"),
            reason("PAST_ARREARS", "You have paid late on loans with us", "Umechelewa kulipa mikopo yako kwetu"),
            reason("LOW_SAVINGS", "Your savings with us are low compared with the loan", "Akiba yako kwetu ni ndogo ukilinganisha na mkopo"),
            reason("HIGH_DEBT_SERVICE", "Your loan repayments would take a large share of your income", "Marejesho ya mikopo yangechukua sehemu kubwa ya mapato yako"),
            reason("MANY_LENDERS", "You already have loans with several other lenders", "Tayari una mikopo kwa wakopeshaji wengine kadhaa"),
            reason("ARREARS_ELSEWHERE", "The credit bureau shows late payments with another lender", "Taarifa ya mikopo inaonyesha umechelewa kulipa kwa mkopeshaji mwingine"),
            reason("NO_BUREAU_FILE", "We could not see your credit history with other lenders", "Hatukuweza kuona historia yako ya mikopo kwa wakopeshaji wengine"),
            reason("LOW_COLLATERAL", "The security offered covers little of the loan", "Dhamana iliyotolewa inafunika sehemu ndogo ya mkopo"),
            reason("FEW_GUARANTORS", "Few guarantors have accepted to support the loan", "Wadhamini wachache wamekubali kudhamini mkopo"),
            reason("HIGH_RISK_PROFILE", "Your customer profile needs additional checks", "Taarifa zako zinahitaji uhakiki wa ziada"),
            reason("ABOVE_AFFORDABLE", "The amount is more than your income can repay", "Kiasi hiki ni zaidi ya kile mapato yako yanaweza kulipa"));

    private static Map.Entry<String, Reason> reason(String code, String en, String sw) {
        return Map.entry(code, new Reason(code, en, sw));
    }

    /** The built-in scorecard (version 0) until the institution approves its own; typical micro-lending weights. */
    public static Config defaults() {
        return new Config(400, List.of(
                new Characteristic("LOAN_CYCLE", "SHORT_HISTORY", null, List.of(bin(null, 2, 0), bin(2, 3, 20), bin(3, 5, 35), bin(5, null, 50))),
                new Characteristic("REPAID_LOANS", "FEW_REPAID", null, List.of(bin(null, 1, 0), bin(1, 2, 20), bin(2, 4, 35), bin(4, null, 50))),
                new Characteristic("WORST_DPD_HERE", "PAST_ARREARS", "FIRST_LOAN", List.of(missing(15), bin(null, 1, 60), bin(1, 8, 40), bin(8, 31, 10), bin(31, null, -60))),
                new Characteristic("SAVINGS_TO_LOAN_PCT", "LOW_SAVINGS", null, List.of(bin(null, 5, 0), bin(5, 10, 15), bin(10, 25, 30), bin(25, null, 45))),
                new Characteristic("DEBT_SERVICE_PCT", "HIGH_DEBT_SERVICE", null, List.of(missing(0), bin(null, 20, 60), bin(20, 35, 40), bin(35, 45, 15), bin(45, null, -20))),
                new Characteristic("OTHER_LENDERS", "MANY_LENDERS", "NO_BUREAU_FILE", List.of(missing(5), bin(null, 1, 30), bin(1, 2, 15), bin(2, 3, 0), bin(3, null, -30))),
                new Characteristic("BUREAU_ARREARS_DAYS", "ARREARS_ELSEWHERE", "NO_BUREAU_FILE", List.of(missing(5), bin(null, 1, 30), bin(1, 31, 0), bin(31, null, -60))),
                new Characteristic("COLLATERAL_COVERAGE_PCT", "LOW_COLLATERAL", null, List.of(bin(null, 1, 0), bin(1, 50, 10), bin(50, 100, 25), bin(100, null, 40))),
                new Characteristic("GUARANTORS", "FEW_GUARANTORS", null, List.of(bin(null, 1, 0), bin(1, 2, 15), bin(2, null, 25))),
                new Characteristic("KYC_RISK", "HIGH_RISK_PROFILE", null, List.of(missing(0), bin(null, 1, 20), bin(1, 2, 5), bin(2, null, -20)))),
                new Cutoffs(750, 650, 550, 450), false, false, 70, 15); // automated decisions off until the institution approves its own
    }

    private static Bin bin(Integer from, Integer to, int points) {
        return new Bin(from == null ? null : BigDecimal.valueOf(from), to == null ? null : BigDecimal.valueOf(to), false, points);
    }

    private static Bin missing(int points) {
        return new Bin(null, null, true, points);
    }
}
