package tz.com.microfinace.delinquency.entities;

/** Days-past-due buckets of the collections strategy (BP-27). */
public enum Bucket {
    B1_30(1), B31_60(31), B61_90(61), B91_180(91), B180_PLUS(181);

    private final int fromDpd;

    Bucket(int fromDpd) {
        this.fromDpd = fromDpd;
    }

    public static Bucket of(int dpd) {
        Bucket b = B1_30;
        for (Bucket x : values()) if (dpd >= x.fromDpd) b = x;
        return b;
    }
}
