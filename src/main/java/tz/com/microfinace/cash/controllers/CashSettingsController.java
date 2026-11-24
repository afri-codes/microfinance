package tz.com.microfinace.cash.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.dto.*;
import tz.com.microfinace.cash.entities.SessionStatus;
import tz.com.microfinace.cash.services.CashService;

import java.util.UUID;

/** Cash ledger accounts and branch cash positions. */
@Tag(name = "Cash Settings Controller", description = "Ledger accounts for cash and the cash a branch holds")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/cash")
public class CashSettingsController {
    private final CashService cashService;
    private final tz.com.microfinace.cash.services.CashDenominations denominations;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Cash ledger accounts")
    @Permission(name = "View Cash Settings", code = "VIEW_CASH_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> getSettings(Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getSettings(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set cash ledger accounts")
    @Permission(name = "Update Cash Settings", code = "UPDATE_CASH_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody @Valid CashSettingsDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.updateSettings(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Branch cash position", description = "Vaults, open tills and cash in transit")
    @Permission(name = "View Cash Position", code = "VIEW_CASH_POSITION")
    @GetMapping("/positions/{branchId}")
    public ResponseEntity<?> position(@PathVariable UUID branchId, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.position(branchId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    public record DenominationsRequest(java.util.List<java.math.BigDecimal> values) {
    }

    public record FindingRequest(String finding) {
    }

    @Operation(summary = "Notes and coins of a currency", description = "The institution's list, else the central bank's; counts may use only these")
    @Permission(name = "View Cash Denominations", code = "VIEW_CASH_DENOMINATIONS")
    @GetMapping("/denominations/{currency}")
    public ResponseEntity<?> denominations(@PathVariable String currency, Authentication authentication) {
        AuthContext c = ctx(authentication);
        return apiResponseUtil.getResponse(denominations.of(c.tenantId(), currency.toUpperCase(java.util.Locale.ROOT)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set the notes and coins of a currency", description = "An empty list goes back to the central bank's list")
    @Permission(name = "Update Cash Denominations", code = "UPDATE_CASH_DENOMINATIONS")
    @PutMapping("/denominations/{currency}")
    public ResponseEntity<?> setDenominations(@PathVariable String currency, @RequestBody DenominationsRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(denominations.set(currency, request.values(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Surprise counts under investigation", description = "Counts that did not agree with the books (BP-33 step 8)")
    @Permission(name = "View Cash Investigations", code = "VIEW_CASH_INVESTIGATIONS")
    @GetMapping("/investigations")
    public ResponseEntity<?> investigations(Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.investigations(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record the finding of an investigation", description = "Not by who counted; a till with an open investigation cannot close")
    @Permission(name = "Resolve Cash Investigation", code = "RESOLVE_CASH_INVESTIGATION")
    @PostMapping("/counts/{id}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @RequestBody FindingRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.resolveInvestigation(id, request.finding(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
