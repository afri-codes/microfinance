package tz.com.microfinace.eod.entities;

/** Regulatory loan classes by days past due (BP-37 example; rates are set per institution). */
public enum ParClass {
    CURRENT(0), ESPECIALLY_MENTIONED(1), SUBSTANDARD(31), DOUBTFUL(61), LOSS(91);

    private final int fromDpd;

    ParClass(int fromDpd) {
        this.fromDpd = fromDpd;
    }

    public static ParClass of(int dpd) {
        ParClass result = CURRENT;
        for (ParClass c : values()) {
            if (dpd >= c.fromDpd) result = c;
        }
        return result;
    }
}
