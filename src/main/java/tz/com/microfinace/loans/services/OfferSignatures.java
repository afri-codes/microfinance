package tz.com.microfinace.loans.services;

import java.util.UUID;

/** Whether the customer has signed the offer of an application (BP-21); implemented by the document package. */
public interface OfferSignatures {
    boolean isSigned(UUID tenantId, UUID applicationId);
}
