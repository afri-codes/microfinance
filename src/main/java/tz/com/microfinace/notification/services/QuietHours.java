package tz.com.microfinace.notification.services;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** Quiet hours (BP-44): a window that may run past midnight, e.g. 20:00 to 07:00. */
public final class QuietHours {
    private QuietHours() {
    }

    /** When the window that {@code now} falls in ends, or null when {@code now} is outside it (or there are no quiet hours). */
    public static LocalDateTime endIfQuiet(LocalTime from, LocalTime to, LocalDateTime now) {
        if (from == null || to == null || from.equals(to)) return null;
        LocalTime t = now.toLocalTime();
        boolean overnight = from.isAfter(to);
        boolean quiet = overnight ? (!t.isBefore(from) || t.isBefore(to)) : (!t.isBefore(from) && t.isBefore(to));
        if (!quiet) return null;
        LocalDateTime end = now.toLocalDate().atTime(to);
        return end.isAfter(now) ? end : end.plusDays(1);
    }
}
