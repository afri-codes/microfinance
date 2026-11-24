package tz.com.microfinace.documentGeneration.services;

import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;

import java.util.Set;
import java.util.UUID;

/**
 * How a customer can take in the key facts, given their recorded accessibility needs (E-39), answered by the
 * localisation package: a customer who cannot read needs them read aloud or recorded; one who cannot hear needs them
 * in writing. Empty = any channel.
 */
public interface CustomerAccessNeeds {
    Set<DeliveryChannel> acceptableDeliveries(UUID tenantId, UUID customerId);
}
