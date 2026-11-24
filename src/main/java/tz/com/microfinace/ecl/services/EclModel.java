package tz.com.microfinace.ecl.services;

import tz.com.microfinace.ecl.entities.LoanFlag;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * IFRS 9 staging and measurement (BP-54), without storage so it can be checked on its own.
 * <ul>
 *   <li>Stage 3 (credit-impaired): days past due above the stage 3 threshold, or legal action.</li>
 *   <li>Stage 2 (significant increase in credit risk): above the stage 2 threshold, restructured, or on the watch list.</li>
 *   <li>Stage 1: performing.</li>
 * </ul>
 * ECL = PD x LGD x EAD per scenario, weighted by the scenarios' weights. PD is a yearly rate turned into the
 * probability of default over the horizon, 1 - (1 - PD)^(months / 12): 12 months (or less when the loan matures
 * sooner) in stage 1, the remaining life in stage 2; stage 3 has defaulted (PD 1).
 */
public final class EclModel {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private EclModel() {
    }

    /** Yearly PD and LGD, as percentages. */
    public record PdLgd(BigDecimal pdPercent, BigDecimal lgdPercent) {
    }

    /** weight as a fraction (0.6 = 60%). */
    public record Scenario(String name, BigDecimal weight, BigDecimal pdMultiplier, BigDecimal lgdMultiplier) {
    }

    public record Staged(int stage, String reason) {
    }

    /** pd over the horizon and lgd weighted across the scenarios; ecl in the EAD's currency. */
    public record Measure(int horizonMonths, BigDecimal pd, BigDecimal pd12, BigDecimal lgd, BigDecimal ecl) {
    }

    public static Staged stage(int dpd, Set<LoanFlag.Kind> flags, int stage2Dpd, int stage3Dpd) {
        if (dpd > stage3Dpd) return new Staged(3, "DPD " + dpd + " > " + stage3Dpd);
        if (flags.contains(LoanFlag.Kind.LEGAL)) return new Staged(3, "legal action");
        if (dpd > stage2Dpd) return new Staged(2, "DPD " + dpd + " > " + stage2Dpd);
        if (flags.contains(LoanFlag.Kind.RESTRUCTURED)) return new Staged(2, "restructured");
        if (flags.contains(LoanFlag.Kind.WATCH_LIST)) return new Staged(2, "on the watch list");
        return new Staged(1, "performing");
    }

    /** Whole months to maturity, at least 1 (a loan past maturity still has a month's exposure). */
    public static int remainingMonths(LocalDate asOf, LocalDate maturity) {
        if (maturity == null) return 12;
        long months = ChronoUnit.MONTHS.between(asOf, maturity);
        if (asOf.plusMonths(months).isBefore(maturity)) months++; // a part month counts
        return (int) Math.max(1, months);
    }

    public static Measure measure(int stage, BigDecimal ead, PdLgd p, List<Scenario> scenarios, int remainingMonths, int scale) {
        int horizon = stage == 1 ? Math.min(12, remainingMonths) : remainingMonths;
        BigDecimal yearly = p.pdPercent().divide(HUNDRED, MC), lgd = p.lgdPercent().divide(HUNDRED, MC);
        BigDecimal pd = BigDecimal.ZERO, pd12 = BigDecimal.ZERO, weightedLgd = BigDecimal.ZERO, ecl = BigDecimal.ZERO;
        for (Scenario s : scenarios) {
            BigDecimal annual = yearly.multiply(s.pdMultiplier(), MC).min(BigDecimal.ONE);
            BigDecimal pdS = stage == 3 ? BigDecimal.ONE : over(annual, horizon);
            BigDecimal pd12S = stage == 3 ? BigDecimal.ONE : over(annual, Math.min(12, remainingMonths));
            BigDecimal lgdS = lgd.multiply(s.lgdMultiplier(), MC).min(BigDecimal.ONE);
            pd = pd.add(s.weight().multiply(pdS, MC), MC);
            pd12 = pd12.add(s.weight().multiply(pd12S, MC), MC);
            weightedLgd = weightedLgd.add(s.weight().multiply(lgdS, MC), MC);
            ecl = ecl.add(s.weight().multiply(pdS, MC).multiply(lgdS, MC).multiply(ead, MC), MC);
        }
        return new Measure(horizon, pd.setScale(8, RoundingMode.HALF_UP), pd12.setScale(8, RoundingMode.HALF_UP),
                weightedLgd.setScale(8, RoundingMode.HALF_UP), ecl.setScale(scale, RoundingMode.HALF_UP));
    }

    /** 1 - (1 - yearly)^(months / 12) */
    static BigDecimal over(BigDecimal yearly, int months) {
        double survive = Math.pow(1 - yearly.doubleValue(), months / 12.0);
        return BigDecimal.valueOf(1 - survive).max(BigDecimal.ZERO).min(BigDecimal.ONE);
    }

    /**
     * Splits an amount over keys in proportion to their weights (rounded to the scale; the largest key takes the
     * rounding). Equal shares when every weight is zero.
     */
    public static <K> Map<K, BigDecimal> allocate(BigDecimal amount, Map<K, BigDecimal> weights, int scale) {
        Map<K, BigDecimal> out = new LinkedHashMap<>();
        if (weights.isEmpty() || amount.signum() == 0) return out;
        BigDecimal total = weights.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        K largest = null;
        BigDecimal given = BigDecimal.ZERO;
        for (Map.Entry<K, BigDecimal> e : weights.entrySet()) {
            BigDecimal share = total.signum() == 0 ? amount.divide(BigDecimal.valueOf(weights.size()), scale, RoundingMode.DOWN)
                    : amount.multiply(e.getValue(), MC).divide(total, scale, RoundingMode.DOWN);
            out.put(e.getKey(), share);
            given = given.add(share);
            if (largest == null || e.getValue().compareTo(weights.get(largest)) > 0) largest = e.getKey();
        }
        out.merge(largest, amount.subtract(given), BigDecimal::add);
        return out;
    }
}
