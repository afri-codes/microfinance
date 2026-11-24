package tz.com.microfinace.accounting.services;

import java.util.UUID;

/** finance.journal.v1: an entry was posted, or a period closed (reference = entry number or yyyy-MM). */
public record AccountingEvent(Type type, UUID tenantId, UUID id, String reference, UUID actorId) {
    public enum Type { JOURNAL_POSTED, PERIOD_CLOSED }
}
