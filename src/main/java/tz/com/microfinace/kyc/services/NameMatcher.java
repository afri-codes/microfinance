package tz.com.microfinace.kyc.services;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Name similarity for screening: Jaro-Winkler on upper-case names with accents and punctuation removed and words
 * sorted, so "Juma Asha" and "ASHA JUMA" compare equal. 1.0 means identical.
 */
public final class NameMatcher {
    private NameMatcher() {
    }

    public static double similarity(String a, String b) {
        String x = normalize(a);
        String y = normalize(b);
        if (x.isEmpty() || y.isEmpty()) return 0;
        return jaroWinkler(x, y);
    }

    static String normalize(String name) {
        if (name == null) return "";
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return Arrays.stream(plain.toUpperCase(Locale.ROOT).replaceAll("[^A-Z ]", " ").trim().split("\\s+"))
                .filter(t -> !t.isEmpty()).sorted().collect(Collectors.joining(" "));
    }

    static double jaroWinkler(String s, String t) {
        if (s.equals(t)) return 1.0;
        int range = Math.max(0, Math.max(s.length(), t.length()) / 2 - 1);
        boolean[] sMatched = new boolean[s.length()];
        boolean[] tMatched = new boolean[t.length()];
        int matches = 0;
        for (int i = 0; i < s.length(); i++) {
            for (int j = Math.max(0, i - range); j < Math.min(t.length(), i + range + 1); j++) {
                if (!tMatched[j] && s.charAt(i) == t.charAt(j)) {
                    sMatched[i] = tMatched[j] = true;
                    matches++;
                    break;
                }
            }
        }
        if (matches == 0) return 0;
        int transpositions = 0;
        for (int i = 0, j = 0; i < s.length(); i++) {
            if (!sMatched[i]) continue;
            while (!tMatched[j]) j++;
            if (s.charAt(i) != t.charAt(j)) transpositions++;
            j++;
        }
        double m = matches;
        double jaro = (m / s.length() + m / t.length() + (m - transpositions / 2.0) / m) / 3.0;
        int prefix = 0;
        while (prefix < Math.min(4, Math.min(s.length(), t.length())) && s.charAt(prefix) == t.charAt(prefix)) prefix++;
        return jaro + prefix * 0.1 * (1 - jaro);
    }
}
