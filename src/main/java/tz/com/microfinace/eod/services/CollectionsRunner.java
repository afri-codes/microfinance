package tz.com.microfinace.eod.services;

import java.time.LocalDate;
import java.util.UUID;

/** For end-of-day: delinquency cases, buckets, promises and notices (BP-27), implemented by the delinquency package. */
public interface CollectionsRunner {

    /** Brings the cases in line with the day's arrears; returns what changed. */
    String daily(UUID tenantId, LocalDate date, UUID actorId);
}
