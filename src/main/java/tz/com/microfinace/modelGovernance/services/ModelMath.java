package tz.com.microfinace.modelGovernance.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** The measures BP-62 judges a model by: AUC and Gini, the population stability index, and approval-rate ratios. */
public final class ModelMath {
    public static final List<String> BANDS = List.of("A", "B", "C", "D", "E");
    private static final double FLOOR = 0.0001;

    private ModelMath() {
    }

    public record GroupRate(int n, int favourable, BigDecimal rate) {
    }

    /**
     * @param groups   attribute -> group -> its rate
     * @param ratios   attribute -> lowest group rate over the highest, among groups with enough cases
     * @param minRatio the lowest of those, and where it is
     */
    public record Fairness(Map<String, Map<String, GroupRate>> groups, Map<String, BigDecimal> ratios, BigDecimal minRatio, String worst) {
    }

    /**
     * Probability that a good case scores above a bad one (higher score = lower risk), ties counting half;
     * null without both goods and bads.
     */
    public static BigDecimal auc(List<Integer> scores, List<Boolean> bad) {
        int n = scores.size();
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        Arrays.sort(idx, Comparator.comparingInt(scores::get));
        double[] rank = new double[n];
        for (int i = 0; i < n; ) {
            int j = i;
            while (j + 1 < n && scores.get(idx[j + 1]).equals(scores.get(idx[i]))) j++;
            double avg = (i + j) / 2.0 + 1;
            for (int k = i; k <= j; k++) rank[idx[k]] = avg;
            i = j + 1;
        }
        long goods = 0, bads = 0;
        double goodRanks = 0;
        for (int i = 0; i < n; i++) {
            if (bad.get(i)) {
                bads++;
            } else {
                goods++;
                goodRanks += rank[i];
            }
        }
        if (goods == 0 || bads == 0) return null;
        return BigDecimal.valueOf((goodRanks - goods * (goods + 1) / 2.0) / (goods * (double) bads)).setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal gini(BigDecimal auc) {
        return auc == null ? null : auc.multiply(BigDecimal.valueOf(2)).subtract(BigDecimal.ONE).setScale(4, RoundingMode.HALF_UP);
    }

    public static Map<String, Integer> bandCounts(Collection<String> bands) {
        Map<String, Integer> out = new LinkedHashMap<>();
        BANDS.forEach(b -> out.put(b, 0));
        bands.forEach(b -> out.merge(b, 1, Integer::sum));
        return out;
    }

    public static Map<String, BigDecimal> shares(Map<String, Integer> counts) {
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        counts.forEach((k, v) -> out.put(k, total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(v / (double) total).setScale(4, RoundingMode.HALF_UP)));
        return out;
    }

    /** Sum over bands of (actual - expected) x ln(actual / expected); shares floored so an empty band does not divide by zero. */
    public static BigDecimal psi(Map<String, BigDecimal> expected, Map<String, Integer> actual) {
        int total = actual.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0 || expected == null || expected.isEmpty()) return null;
        Set<String> keys = new LinkedHashSet<>(expected.keySet());
        keys.addAll(actual.keySet());
        double psi = 0;
        for (String k : keys) {
            double e = Math.max(Optional.ofNullable(expected.get(k)).map(BigDecimal::doubleValue).orElse(0.0), FLOOR);
            double a = Math.max(actual.getOrDefault(k, 0) / (double) total, FLOOR);
            psi += (a - e) * Math.log(a / e);
        }
        return BigDecimal.valueOf(psi).setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * Favourable-outcome rate per group of each attribute and the lowest-over-highest ratio (the four-fifths rule).
     * Groups smaller than minGroup, and UNKNOWN, are shown but left out of the ratio.
     */
    public static Fairness fairness(List<Map<String, String>> attributes, List<Boolean> favourable, int minGroup) {
        Map<String, Map<String, int[]>> counts = new TreeMap<>();
        for (int i = 0; i < attributes.size(); i++) {
            for (Map.Entry<String, String> e : attributes.get(i).entrySet()) {
                int[] c = counts.computeIfAbsent(e.getKey(), k -> new TreeMap<>()).computeIfAbsent(e.getValue() == null ? "UNKNOWN" : e.getValue(), k -> new int[2]);
                c[0]++;
                if (favourable.get(i)) c[1]++;
            }
        }
        Map<String, Map<String, GroupRate>> groups = new TreeMap<>();
        Map<String, BigDecimal> ratios = new TreeMap<>();
        BigDecimal min = null;
        String worst = null;
        for (Map.Entry<String, Map<String, int[]>> attr : counts.entrySet()) {
            Map<String, GroupRate> rates = new TreeMap<>();
            double lo = Double.MAX_VALUE, hi = -1;
            String loGroup = null, hiGroup = null;
            for (Map.Entry<String, int[]> g : attr.getValue().entrySet()) {
                int n = g.getValue()[0], f = g.getValue()[1];
                double r = f / (double) n;
                rates.put(g.getKey(), new GroupRate(n, f, BigDecimal.valueOf(r).setScale(4, RoundingMode.HALF_UP)));
                if (n < minGroup || "UNKNOWN".equals(g.getKey())) continue;
                if (r < lo) { lo = r; loGroup = g.getKey(); }
                if (r > hi) { hi = r; hiGroup = g.getKey(); }
            }
            groups.put(attr.getKey(), rates);
            if (loGroup == null || loGroup.equals(hiGroup)) continue; // fewer than two groups to compare
            BigDecimal ratio = hi <= 0 ? BigDecimal.ONE.setScale(4) : BigDecimal.valueOf(lo / hi).setScale(4, RoundingMode.HALF_UP);
            ratios.put(attr.getKey(), ratio);
            if (min == null || ratio.compareTo(min) < 0) {
                min = ratio;
                worst = attr.getKey() + ": " + loGroup + " " + rates.get(loGroup).rate() + " against " + hiGroup + " " + rates.get(hiGroup).rate();
            }
        }
        return new Fairness(groups, ratios, min, worst);
    }
}
