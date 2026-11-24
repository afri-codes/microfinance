package tz.com.microfinace.product.entities;

/** When accrued savings interest is credited to the account (BP-15). */
public enum InterestPostingFrequency {
    MONTHLY(1), QUARTERLY(3), SEMI_ANNUALLY(6), ANNUALLY(12), AT_MATURITY(0);

    private final int months;

    InterestPostingFrequency(int months) {
        this.months = months;
    }

    /** Months between postings; 0 = only at maturity. */
    public int months() {
        return months;
    }
}
