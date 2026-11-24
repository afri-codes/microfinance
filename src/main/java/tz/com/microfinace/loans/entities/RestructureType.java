package tz.com.microfinace.loans.entities;

/** How a loan is restructured (BP-24, FR-LON-17). */
public enum RestructureType {
    /** More instalments for what is left. */
    TENURE_EXTENSION,
    /** Lower instalments over the same or a longer tenure (with a rate change or extension). */
    INSTALMENT_REDUCTION,
    /** Interest only for some instalments, then principal and interest. */
    MORATORIUM_PRINCIPAL,
    /** No payments for some periods; their interest is added to the first instalment after. */
    MORATORIUM_FULL,
    RATE_CHANGE
}
