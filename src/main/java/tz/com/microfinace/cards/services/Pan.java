package tz.com.microfinace.cards.services;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** PCI DSS: spots a primary account number (13 to 19 digits, spaces or dashes allowed, passing the Luhn check) so it is refused, never kept or logged. */
public final class Pan {
    private static final Pattern CANDIDATE = Pattern.compile("(?<![0-9])(?:[0-9][ -]?){12,18}[0-9](?![0-9])");

    private Pan() {
    }

    public static boolean containsPan(String text) {
        if (text == null) return false;
        Matcher m = CANDIDATE.matcher(text);
        while (m.find()) {
            if (luhn(m.group().replaceAll("[ -]", ""))) return true;
        }
        return false;
    }

    static boolean luhn(String digits) {
        if (digits.length() < 13 || digits.length() > 19) return false;
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }
}
