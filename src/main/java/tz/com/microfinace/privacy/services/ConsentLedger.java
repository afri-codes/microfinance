package tz.com.microfinace.privacy.services;

import java.util.UUID;

/** What services check before using personal data for a purpose (BP-48): a missing consent blocks that use only. */
public interface ConsentLedger {
    boolean allows(UUID tenantId, UUID customerId, String purposeCode);
}
