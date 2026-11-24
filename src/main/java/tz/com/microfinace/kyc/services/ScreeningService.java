package tz.com.microfinace.kyc.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.kyc.dto.ScreeningResolutionRequest;
import tz.com.microfinace.kyc.dto.ScreeningResultResponse;
import tz.com.microfinace.kyc.dto.WatchlistEntryRequest;
import tz.com.microfinace.kyc.dto.WatchlistEntryResponse;
import tz.com.microfinace.kyc.entities.ScreeningResult;
import tz.com.microfinace.kyc.entities.ScreeningStatus;

import java.util.List;
import java.util.UUID;

/** Sanctions, PEP and blacklist screening (FR-CUS-07, BP-08 step 4) and the lists behind it. */
public interface ScreeningService {

    /** Screens a customer against the global lists and the institution's own; returns all the customer's hits. */
    List<ScreeningResult> screen(CustomerKycView customer);

    Page<ScreeningResultResponse> getAlerts(ScreeningStatus status, Pageable pageable, AuthContext ctx);

    /** Compliance decision on a hit. A confirmed sanctions or blacklist match rejects the KYC; a confirmed PEP needs EDD. */
    ScreeningResultResponse resolve(UUID alertId, ScreeningResolutionRequest request, AuthContext ctx);

    /** Re-screens every open customer of one institution (after a list update, BP-09). */
    int rescreenInstitution(UUID tenantId);

    WatchlistEntryResponse addEntry(WatchlistEntryRequest request, AuthContext ctx);

    Page<WatchlistEntryResponse> getEntries(String listName, Pageable pageable, AuthContext ctx);

    void deleteEntry(UUID entryId, AuthContext ctx);
}
