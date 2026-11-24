package tz.com.microfinace.privacy.services;

import java.util.UUID;

/** CONSENT_GRANTED / CONSENT_WITHDRAWN (privacy.consent.v1): subscribers stop processing within the SLA (BP-48). */
public record ConsentChanged(String type, UUID tenantId, UUID customerId, String purpose) {
}
