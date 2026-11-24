package tz.com.microfinace.audit.dto;

import java.util.UUID;

/**
 * Result of re-computing a tenant's hash chain. {@code intact} is false at the first record whose stored hash, or link
 * to the previous one, does not match; {@code brokenAt} is its position and {@code reason} says what differs.
 */
public record ChainVerification(UUID tenantId, boolean intact, long verified, long unsealed, Long brokenAt, Long brokenRecordId,
                                String reason, String headHash) {
}
