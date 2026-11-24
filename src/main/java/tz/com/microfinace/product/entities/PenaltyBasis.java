package tz.com.microfinace.product.entities;

/** How a late-payment penalty is computed (BP-05 step 4). */
public enum PenaltyBasis {
    FLAT, PERCENT_OF_OVERDUE, PERCENT_PER_DAY
}
