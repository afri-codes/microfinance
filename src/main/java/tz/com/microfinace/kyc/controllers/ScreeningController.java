package tz.com.microfinace.kyc.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.kyc.dto.ScreeningResolutionRequest;
import tz.com.microfinace.kyc.dto.WatchlistEntryRequest;
import tz.com.microfinace.kyc.entities.ScreeningStatus;
import tz.com.microfinace.kyc.services.ScreeningService;

import java.util.UUID;

/**
 * Screening alerts (compliance) and screening lists. Platform staff maintain the global sanctions and PEP lists;
 * each institution maintains its own blacklist and watchlists.
 */
@Tag(name = "Screening Controller", description = "Sanctions/PEP/blacklist alerts and screening lists")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kyc")
public class ScreeningController {
    private final ScreeningService screeningService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Screening alerts", description = "POTENTIAL (default) for the compliance queue")
    @Permission(name = "Review Screening Alerts", code = "COMPLIANCE_SCREENING_REVIEW")
    @GetMapping("/screening-alerts")
    public ResponseEntity<?> getAlerts(@RequestParam(required = false) ScreeningStatus status,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size,
                                       Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").ascending());
        return apiResponseUtil.getResponse(screeningService.getAlerts(status, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Resolve a screening alert", description = "TRUE_MATCH on sanctions or blacklist rejects the KYC; "
            + "TRUE_MATCH on PEP requires enhanced due diligence; FALSE_POSITIVE clears it")
    @Permission(name = "Resolve Screening Alert", code = "COMPLIANCE_SCREENING_RESOLVE")
    @PostMapping("/screening-alerts/{alertId}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID alertId, @RequestBody @Valid ScreeningResolutionRequest request,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(screeningService.resolve(alertId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List screening list entries", description = "Platform: global lists; institution: its own lists")
    @Permission(name = "View Watchlists", code = "VIEW_WATCHLISTS")
    @GetMapping("/watchlist-entries")
    public ResponseEntity<?> getEntries(@RequestParam(required = false) String listName,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size,
                                        Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 500), Sort.by("fullName"));
        return apiResponseUtil.getResponse(screeningService.getEntries(listName, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add a list entry", description = "Customers are re-screened after the change")
    @Permission(name = "Add Watchlist Entry", code = "ADD_WATCHLIST_ENTRY")
    @PostMapping("/watchlist-entries")
    public ResponseEntity<?> addEntry(@RequestBody @Valid WatchlistEntryRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(screeningService.addEntry(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Remove a list entry")
    @Permission(name = "Remove Watchlist Entry", code = "REMOVE_WATCHLIST_ENTRY")
    @DeleteMapping("/watchlist-entries/{entryId}")
    public ResponseEntity<?> deleteEntry(@PathVariable UUID entryId, Authentication authentication) {
        screeningService.deleteEntry(entryId, ctx(authentication));
        return apiResponseUtil.getResponse(null, null, "List entry removed", ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
