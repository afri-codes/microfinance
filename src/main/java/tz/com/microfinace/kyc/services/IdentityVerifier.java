package tz.com.microfinace.kyc.services;

import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.kyc.entities.CheckResult;

import java.math.BigDecimal;

/**
 * National ID verification (BP-08 step 2), e.g. NIDA through the integration hub. No implementation exists yet:
 * without one, the check is recorded as UNAVAILABLE and a KYC officer verifies manually.
 */
public interface IdentityVerifier {

    String providerName();

    /** Whether this verifier handles the customer's country and ID type. */
    boolean supports(CustomerKycView customer);

    Outcome verify(CustomerKycView customer);

    record Outcome(CheckResult result, BigDecimal score, String note) {
    }
}
