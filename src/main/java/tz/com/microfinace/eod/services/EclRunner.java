package tz.com.microfinace.eod.services;

import java.time.LocalDate;
import java.util.UUID;

/** For end-of-day: the IFRS 9 ECL run (BP-54), implemented by the ecl package. */
public interface EclRunner {

    /** IFRS 9 runs are on: the regulatory provision then posts to the regulatory book only. */
    boolean enabled(UUID tenantId);

    /** The month-end run, left for review and approval; returns what was done. */
    String monthEnd(UUID tenantId, LocalDate date, UUID actorId);
}
