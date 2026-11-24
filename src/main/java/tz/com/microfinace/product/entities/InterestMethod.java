package tz.com.microfinace.product.entities;

/** How loan interest is computed (FR-PRD-02, BP-05 table):
 * FLAT = rate x original principal over the term; DECLINING_EQUAL_INSTALMENT = annuity on the outstanding balance;
 * DECLINING_EQUAL_PRINCIPAL = equal principal, interest on the outstanding balance; DAILY_ACCRUAL = daily rate x outstanding
 * for the actual days; BALLOON = interest each period, principal at the end. */
public enum InterestMethod {
    FLAT, DECLINING_EQUAL_INSTALMENT, DECLINING_EQUAL_PRINCIPAL, DAILY_ACCRUAL, BALLOON
}
