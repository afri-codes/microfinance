package tz.com.microfinace.product.entities;

import java.util.EnumSet;
import java.util.Set;

/** When a fee is charged. */
public enum FeeChargeTime {
    /** Paid by the customer before or at disbursement / account opening. */
    UPFRONT,
    /** Taken from the loan amount at disbursement. */
    DEDUCTED_AT_DISBURSEMENT,
    /** Divided over the instalments. */
    SPREAD_OVER_INSTALMENTS,
    /** Charged when the event happens (withdrawal, early settlement, closure ...). */
    ON_EVENT,
    /** Charged every month (savings maintenance). */
    MONTHLY;

    public static final Set<FeeChargeTime> LOAN = EnumSet.of(UPFRONT, DEDUCTED_AT_DISBURSEMENT, SPREAD_OVER_INSTALMENTS, ON_EVENT);
    public static final Set<FeeChargeTime> SAVINGS = EnumSet.of(UPFRONT, ON_EVENT, MONTHLY);
}
