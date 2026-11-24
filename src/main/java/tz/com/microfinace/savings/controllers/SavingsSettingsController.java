package tz.com.microfinace.savings.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.savings.dto.*;
import tz.com.microfinace.savings.entities.SavingsAccountStatus;
import tz.com.microfinace.savings.services.*;

import java.time.LocalDate;
import java.util.UUID;

/** Savings settings and the manual end-of-day run. */
@Tag(name = "Savings Settings Controller", description = "Channel ledger accounts, approval thresholds and end-of-day")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/savings-settings")
public class SavingsSettingsController {
    private final SavingsSettingsService settingsService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Savings settings")
    @Permission(name = "View Savings Settings", code = "VIEW_SAVINGS_SETTINGS")
    @GetMapping
    public ResponseEntity<?> getSettings(Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.getSettings(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update savings settings", description = "Channel accounts must be asset posting accounts")
    @Permission(name = "Update Savings Settings", code = "UPDATE_SAVINGS_SETTINGS")
    @PutMapping
    public ResponseEntity<?> updateSettings(@RequestBody @Valid SavingsSettingsDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.updateSettings(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run savings end-of-day", description = "Accrual, interest crediting, maturity, fees, dormancy and hold expiry for a completed date (default yesterday); safe to repeat")
    @Permission(name = "Run Savings End Of Day", code = "RUN_SAVINGS_END_OF_DAY")
    @PostMapping("/end-of-day")
    public ResponseEntity<?> runEndOfDay(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.runEndOfDay(date, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
