package tz.com.microfinace.privacy.services;

import java.util.UUID;

/**
 * Integrations call this before sending personal data to a recipient (BP-47 step 3, BP-51 step 3, FR-TEN-13): within
 * the institution's country it passes; elsewhere only with an approved, unexpired register entry, and each transfer is
 * logged. Otherwise the call is refused and RESIDENCY_VIOLATION_BLOCKED recorded.
 */
public interface TransferGate {
    void allow(UUID tenantId, String recipientCode, String countryCode, int records, String description);
}
