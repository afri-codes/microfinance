package tz.com.microfinace.eod.services;

import java.time.LocalDate;
import java.util.UUID;

/** scheduler.business-date.v1: a business date of an institution is closed. */
public record BusinessDateChanged(UUID tenantId, LocalDate closedDate, UUID actorId) {
}
