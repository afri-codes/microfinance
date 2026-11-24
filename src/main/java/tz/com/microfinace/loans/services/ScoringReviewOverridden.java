package tz.com.microfinace.loans.services;

import java.util.UUID;

/** An automated decline overturned on human review (BP-63): the application goes back for normal review. */
public record ScoringReviewOverridden(UUID tenantId, UUID applicationId, String reason, UUID actorId) {
}
