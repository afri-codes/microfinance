package tz.com.microfinace.kyc.entities;

/** PASSED/FAILED from a provider or a KYC officer; UNAVAILABLE when no provider is reachable, which needs a manual check. */
public enum CheckResult {
    PASSED, FAILED, UNAVAILABLE
}
