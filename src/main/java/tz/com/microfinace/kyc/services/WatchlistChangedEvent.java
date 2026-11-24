package tz.com.microfinace.kyc.services;

import java.util.UUID;

/** A screening list changed: tenantId is the institution whose own list changed, or null for a global list. */
public record WatchlistChangedEvent(UUID tenantId, String listName) {
}
