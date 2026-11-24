package tz.com.microfinace.payment.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;

/**
 * Confirmation-of-payee name comparison (BP-58 step 2). Names are compared as sets of words, ignoring case,
 * accents, punctuation, titles and word order; a missing middle name still matches. Otherwise the similarity is the
 * better of Jaro-Winkler on the sorted names and the average best-word similarity, capped below a match: a name
 * spelt differently is at most a close match.
 */
public final class NameMatcher {
    private static final Set<String> TITLES = Set.of("MR", "MRS", "MS", "MISS", "DR", "PROF", "BW", "BI", "BWANA", "BIBI", "HAJI", "MZEE", "SR", "JR");

    /** The highest score a name that matches only approximately can reach (below any sensible match threshold). */
    static final double APPROXIMATE_CAP = 0.899;

    private NameMatcher() {
    }

    public static BigDecimal score(String a, String b) {
        List<String> x = words(a), y = words(b);
        if (x.isEmpty() || y.isEmpty()) return BigDecimal.ZERO;
        Set<String> sx = new HashSet<>(x), sy = new HashSet<>(y);
        if (sx.equals(sy)) return BigDecimal.ONE.setScale(3, RoundingMode.HALF_UP);
        Set<String> small = sx.size() <= sy.size() ? sx : sy, big = small == sx ? sy : sx;
        if (small.size() >= 2 && big.containsAll(small)) return new BigDecimal("0.950"); // e.g. a middle name left out
        double whole = jaroWinkler(String.join(" ", new TreeSet<>(sx)), String.join(" ", new TreeSet<>(sy)));
        double perWord = 0;
        List<String> shorter = x.size() <= y.size() ? x : y, longer = shorter == x ? y : x;
        for (String w : shorter) perWord += longer.stream().mapToDouble(v -> jaroWinkler(w, v)).max().orElse(0);
        perWord = perWord / shorter.size() * ((double) shorter.size() / longer.size() * 0.15 + 0.85); // a little less for a missing word
        // spelt differently: never more than a close match, so a person confirms (BP-58 step 3)
        return BigDecimal.valueOf(Math.min(APPROXIMATE_CAP, Math.max(whole, perWord))).setScale(3, RoundingMode.HALF_UP);
    }

    static List<String> words(String name) {
        if (name == null) return List.of();
        String n = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT).replaceAll("[^A-Z ]", " ");
        List<String> out = new ArrayList<>();
        for (String w : n.trim().split("\\s+")) if (!w.isBlank() && !TITLES.contains(w)) out.add(w);
        return out;
    }

    static double jaroWinkler(String s, String t) {
        if (s.equals(t)) return 1;
        int window = Math.max(0, Math.max(s.length(), t.length()) / 2 - 1);
        boolean[] ms = new boolean[s.length()], mt = new boolean[t.length()];
        int matches = 0;
        for (int i = 0; i < s.length(); i++) {
            for (int j = Math.max(0, i - window); j < Math.min(t.length(), i + window + 1); j++) {
                if (!mt[j] && s.charAt(i) == t.charAt(j)) {
                    ms[i] = mt[j] = true;
                    matches++;
                    break;
                }
            }
        }
        if (matches == 0) return 0;
        int k = 0, transpositions = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!ms[i]) continue;
            while (!mt[k]) k++;
            if (s.charAt(i) != t.charAt(k)) transpositions++;
            k++;
        }
        double m = matches, jaro = (m / s.length() + m / t.length() + (m - transpositions / 2.0) / m) / 3;
        int prefix = 0;
        while (prefix < Math.min(4, Math.min(s.length(), t.length())) && s.charAt(prefix) == t.charAt(prefix)) prefix++;
        return jaro + prefix * 0.1 * (1 - jaro);
    }
}
