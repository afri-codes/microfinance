package tz.com.microfinace.localisation.services;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.*;

/**
 * Country packs (BP-79 step 2): currency, calling code, languages, time zone, fiscal year, regulator, ID documents and
 * the public holidays with fixed dates (Easter is computed; holidays on the lunar calendar, such as Eid, are added by the
 * institution each year when announced). Tax rules, report templates and retention rules live in their own packages
 * and are checked by the readiness review.
 */
public final class CountryPacks {
    public record Pack(String country, int version, String currency, String callingCode, List<String> languages, String timeZone, int fiscalYearStartMonth,
                       String regulator, String dataProtectionLaw, List<String> idDocuments, Map<MonthDay, String> fixedHolidays, boolean easter,
                       List<String> moveableToAdd) {
    }

    private static final Map<String, Pack> PACKS = Map.of(
            "TZ", new Pack("TZ", 1, "TZS", "255", List.of("sw", "en"), "Africa/Dar_es_Salaam", 1, "Bank of Tanzania",
                    "Personal Data Protection Act 2022", List.of("NATIONAL_ID (NIDA)", "VOTER_ID", "PASSPORT", "DRIVING_LICENCE"),
                    holidays(new Object[][]{{1, 1, "New Year's Day"}, {1, 12, "Zanzibar Revolution Day"}, {4, 7, "Karume Day"}, {4, 26, "Union Day"},
                            {5, 1, "Workers' Day"}, {7, 7, "Saba Saba"}, {8, 8, "Nane Nane"}, {10, 14, "Nyerere Day"}, {12, 9, "Independence Day"},
                            {12, 25, "Christmas Day"}, {12, 26, "Boxing Day"}}), true, List.of("Eid al-Fitr", "Eid al-Adha", "Maulid")),
            "KE", new Pack("KE", 1, "KES", "254", List.of("en", "sw"), "Africa/Nairobi", 1, "Central Bank of Kenya", "Data Protection Act 2019",
                    List.of("NATIONAL_ID", "PASSPORT", "ALIEN_ID"),
                    holidays(new Object[][]{{1, 1, "New Year's Day"}, {5, 1, "Labour Day"}, {6, 1, "Madaraka Day"}, {10, 20, "Mashujaa Day"},
                            {12, 12, "Jamhuri Day"}, {12, 25, "Christmas Day"}, {12, 26, "Boxing Day"}}), true, List.of("Eid al-Fitr")));

    /** Languages written right to left: the UIs mirror their layout. */
    public static final Set<String> RTL = Set.of("ar", "fa", "he", "ur");

    private CountryPacks() {
    }

    public static Optional<Pack> of(String country) {
        return Optional.ofNullable(country == null ? null : PACKS.get(country));
    }

    public static Collection<Pack> all() {
        return PACKS.values();
    }

    /** The pack's fixed and Easter holidays of a year. */
    public static Map<LocalDate, String> holidaysOf(Pack p, int year) {
        Map<LocalDate, String> out = new TreeMap<>();
        p.fixedHolidays().forEach((md, name) -> out.put(md.atYear(year), name));
        if (p.easter()) {
            LocalDate easter = easterSunday(year);
            out.put(easter.minusDays(2), "Good Friday");
            out.put(easter.plusDays(1), "Easter Monday");
        }
        return out;
    }

    /** Western Easter Sunday (the anonymous Gregorian algorithm). */
    static LocalDate easterSunday(int y) {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3, h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7, m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31, day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(y, month, day);
    }

    private static Map<MonthDay, String> holidays(Object[][] rows) {
        Map<MonthDay, String> out = new LinkedHashMap<>();
        for (Object[] r : rows) out.put(MonthDay.of((Integer) r[0], (Integer) r[1]), (String) r[2]);
        return out;
    }
}
