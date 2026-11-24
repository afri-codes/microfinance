package tz.com.microfinace.tax.services;

import tz.com.microfinace.tax.entities.TaxSettings;

import java.util.Map;

/** The tax authority's receipt interface (TRA EFDMS, KRA eTIMS) behind one call (BP-57). */
public interface EInvoiceGateway {
    /**
     * @param accepted  the authority took the receipt (reference and verification code given)
     * @param permanent the authority refused it for good (fix and resubmit); otherwise a failure is retried
     */
    record Result(boolean accepted, boolean permanent, String reference, String verificationCode, String verificationUrl, String error) {
    }

    Result submit(java.util.UUID tenantId, TaxSettings settings, Map<String, Object> receipt);
}
