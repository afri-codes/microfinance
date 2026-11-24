package tz.com.microfinace.compliance.services;

import java.util.UUID;

/** Compliance released (or blocked) a held payment; the package that holds it posts (or refuses) it. */
public record AmlHoldDecided(UUID tenantId, String reference, boolean released, UUID alertId, UUID actorId) {
}
