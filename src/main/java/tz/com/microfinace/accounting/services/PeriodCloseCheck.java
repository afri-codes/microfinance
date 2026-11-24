package tz.com.microfinace.accounting.services;

import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

/**
 * Lets other packages hold a month-end close (BP-37 step 1: all end-of-day runs done, reconciliations signed, suspense
 * cleared). End-of-day and reconciliation provide beans when they exist.
 */
public interface PeriodCloseCheck {

    /** Why the period cannot be closed yet, or empty. */
    Optional<String> blockingReason(UUID tenantId, YearMonth period);
}
