package tz.com.microfinace.eod.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.eod.dto.*;
import tz.com.microfinace.eod.entities.EodRun;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** End-of-day orchestration (BP-34) and portfolio at risk (BP-37). */
public interface EodService {

    /** For integrity checks (BP-74 step 5, BP-75): subledgers against the ledger, as the reconciliation step does; empty = agrees. */
    java.util.List<String> reconciliationBreaks(java.util.UUID tenantId);

    EodStatus status(AuthContext ctx);

    /** Runs or resumes the next day to close (or the given date, which must be that day). */
    EodRunResponse run(LocalDate date, AuthContext ctx);

    List<EodRunResponse> history(AuthContext ctx);

    EodRunResponse getRun(UUID runId, AuthContext ctx);

    EodSettingsDto getSettings(AuthContext ctx);

    EodSettingsDto updateSettings(EodSettingsDto request, AuthContext ctx);

    /** From the snapshot of a date (default the latest), optionally one branch. */
    ParReport par(LocalDate date, UUID branchId, AuthContext ctx);

    /** For the scheduler: runs or resumes one date of one institution. */
    EodRun runDay(UUID tenantId, LocalDate date, UUID actorId);
}
