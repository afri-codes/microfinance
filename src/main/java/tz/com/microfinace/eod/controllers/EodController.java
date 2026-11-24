package tz.com.microfinace.eod.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.eod.dto.EodSettingsDto;
import tz.com.microfinace.eod.services.EodService;

import java.time.LocalDate;
import java.util.UUID;

/** End-of-day monitor and start (BP-34), portfolio at risk (BP-37). */
@Tag(name = "End Of Day Controller", description = "Daily close: pre-checks, loans, savings, PAR classification, reconciliation, month-end provision")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/eod")
public class EodController {
    private final EodService eodService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Status", description = "Last closed date, next date to close and what holds it back right now")
    @Permission(name = "View EOD Status", code = "VIEW_EOD_STATUS")
    @GetMapping("/status")
    public ResponseEntity<?> status(Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.status(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run or resume", description = "Closes the next day (default); resumes from the failed step; safe to repeat")
    @Permission(name = "Run EOD", code = "RUN_EOD")
    @PostMapping("/runs")
    public ResponseEntity<?> run(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                 Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.run(date, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Recent runs")
    @Permission(name = "View EOD Runs", code = "VIEW_EOD_RUNS")
    @GetMapping("/runs")
    public ResponseEntity<?> history(Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.history(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run with its steps")
    @Permission(name = "View EOD Run", code = "VIEW_EOD_RUN")
    @GetMapping("/runs/{id}")
    public ResponseEntity<?> getRun(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.getRun(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Provisioning settings")
    @Permission(name = "View EOD Settings", code = "VIEW_EOD_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> getSettings(Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.getSettings(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update provisioning settings", description = "Rates per class (regulator's rules) and provision accounts")
    @Permission(name = "Update EOD Settings", code = "UPDATE_EOD_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody @Valid EodSettingsDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.updateSettings(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Portfolio at risk", description = "PAR 1/30/90 and required provision by class, from a day's snapshot")
    @Permission(name = "View Portfolio At Risk", code = "VIEW_PORTFOLIO_AT_RISK")
    @GetMapping("/par")
    public ResponseEntity<?> par(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                 @RequestParam(required = false) UUID branchId, Authentication authentication) {
        return apiResponseUtil.getResponse(eodService.par(date, branchId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
