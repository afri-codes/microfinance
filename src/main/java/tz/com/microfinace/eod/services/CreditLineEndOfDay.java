package tz.com.microfinace.eod.services;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The credit-line part of end-of-day (BP-68), answered by the creditLines package; returns the problems found. */
public interface CreditLineEndOfDay {
    List<String> runEndOfDay(UUID tenantId, LocalDate date, UUID actorId);
}
