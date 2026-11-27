package tz.com.microfinace.accounting.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.accounting.services.FixedAssets;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.reporting.services.DailySnapshot;

import java.time.LocalDate;
import java.util.UUID;

/** Fixed-asset register (BP-34 month-end depreciation) and the daily figures history (BP-34 step 11). */
@Tag(name = "Fixed Asset Controller", description = "Register, list and dispose of fixed assets; daily figure history")
@RestController
@RequiredArgsConstructor
public class FixedAssetController {
    private final FixedAssets fixedAssets;
    private final DailySnapshot dailySnapshot;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Fixed assets", description = "With cost, accumulated depreciation and status")
    @Permission(name = "View Fixed Assets", code = "VIEW_FIXED_ASSETS")
    @GetMapping("/api/accounting/fixed-assets")
    public ResponseEntity<?> list(Authentication a) {
        return apiResponseUtil.getResponse(fixedAssets.list(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Register a fixed asset", description = "Depreciated straight-line each month end from the month after acquisition")
    @Permission(name = "Register Fixed Asset", code = "REGISTER_FIXED_ASSET")
    @PostMapping("/api/accounting/fixed-assets")
    public ResponseEntity<?> register(@RequestBody FixedAssets.AssetRequest body, Authentication a) {
        return apiResponseUtil.getResponse(fixedAssets.register(body, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Dispose of a fixed asset", description = "Stops depreciation; clear the book value with a journal")
    @Permission(name = "Dispose Fixed Asset", code = "DISPOSE_FIXED_ASSET")
    @PostMapping("/api/accounting/fixed-assets/{id}/dispose")
    public ResponseEntity<?> dispose(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate on,
                                     Authentication a) {
        return apiResponseUtil.getResponse(fixedAssets.dispose(id, on, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A daily figure's history", description = "metric: " + "LOANS_ACTIVE, PORTFOLIO_OUTSTANDING, PAR30_OUTSTANDING, PAR90_OUTSTANDING, "
            + "PROVISION_REQUIRED, SAVINGS_ACCOUNTS, SAVINGS_BALANCE, DISBURSED, REPAYMENTS")
    @Permission(name = "View Daily Metrics", code = "VIEW_DAILY_METRICS")
    @GetMapping("/api/reports/daily-metrics")
    public ResponseEntity<?> history(@RequestParam String metric, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return apiResponseUtil.getResponse(dailySnapshot.history(metric, from, to, ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
