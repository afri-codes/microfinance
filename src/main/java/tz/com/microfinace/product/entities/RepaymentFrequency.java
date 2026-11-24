package tz.com.microfinace.product.entities;

import java.time.LocalDate;

/** How often instalments fall due. */
public enum RepaymentFrequency {
    DAILY(365), WEEKLY(52), FORTNIGHTLY(26), MONTHLY(12), QUARTERLY(4);

    private final int periodsPerYear;

    RepaymentFrequency(int periodsPerYear) {
        this.periodsPerYear = periodsPerYear;
    }

    public int periodsPerYear() {
        return periodsPerYear;
    }

    /** The k-th due date after start (k = 1 is the first instalment). */
    public LocalDate dueDate(LocalDate start, int k) {
        return switch (this) {
            case DAILY -> start.plusDays(k);
            case WEEKLY -> start.plusWeeks(k);
            case FORTNIGHTLY -> start.plusWeeks(2L * k);
            case MONTHLY -> start.plusMonths(k);
            case QUARTERLY -> start.plusMonths(3L * k);
        };
    }
}
