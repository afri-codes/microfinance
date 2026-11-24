package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.dto.FiscalPeriodResponse;
import tz.com.microfinace.auth.services.AuthContext;

import java.util.List;

/** Month-end close (BP-37, FR-FIN-07): a closed month takes no postings; reopening is a separate, audited permission. */
public interface PeriodService {

    List<FiscalPeriodResponse> getPeriods(AuthContext ctx);

    /**
     * Closes a month (yyyy-MM) that has ended, after every earlier month, with no journals waiting for approval in it.
     * Closing the last month of the fiscal year first posts the year-end entry (income and expenses to retained earnings).
     */
    FiscalPeriodResponse close(String period, AuthContext ctx);

    /** Only the latest closed month; a year-end entry posted at its close is reversed. */
    FiscalPeriodResponse reopen(String period, String reason, AuthContext ctx);
}
