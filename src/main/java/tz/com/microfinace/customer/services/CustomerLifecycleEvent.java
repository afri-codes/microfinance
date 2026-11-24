package tz.com.microfinace.customer.services;

import tz.com.microfinace.customer.entities.CustomerStatus;

import java.util.UUID;

/**
 * Published (Spring application event) when a customer is created, activated, changes status, has identity data
 * changed, or is merged. Other packages react without calling the customer package: KYC re-checks on IDENTITY_CHANGED,
 * savings and loans re-point accounts to {@code survivorId} on MERGED. Listen with {@code @TransactionalEventListener}.
 */
public record CustomerLifecycleEvent(Type type, UUID tenantId, UUID customerId, String customerNo, CustomerStatus status,
                                     UUID survivorId, UUID actorId) {
    public enum Type { CREATED, ACTIVATED, STATUS_CHANGED, IDENTITY_CHANGED, MERGED }
}
