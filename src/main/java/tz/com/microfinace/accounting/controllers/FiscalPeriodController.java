package tz.com.microfinace.accounting.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.accounting.dto.*;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.services.*;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Month-end close (BP-37). */
@Tag(name = "Fiscal Period Controller", description = "Close and reopen fiscal months")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/fiscal-periods")
public class FiscalPeriodController {
    private final PeriodService periodService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List periods")
    @Permission(name = "View Fiscal Periods", code = "VIEW_FISCAL_PERIODS")
    @GetMapping
    public ResponseEntity<?> getPeriods(Authentication authentication) {
        return apiResponseUtil.getResponse(periodService.getPeriods(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Close a month", description = "yyyy-MM; the last month of the fiscal year also posts the year-end entry")
    @Permission(name = "Close Fiscal Period", code = "CLOSE_FISCAL_PERIOD")
    @PostMapping("/{period}/close")
    public ResponseEntity<?> close(@PathVariable String period, Authentication authentication) {
        return apiResponseUtil.getResponse(periodService.close(period, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reopen a month", description = "Latest closed month only; needs a reason")
    @Permission(name = "Reopen Fiscal Period", code = "REOPEN_FISCAL_PERIOD")
    @PostMapping("/{period}/reopen")
    public ResponseEntity<?> reopen(@PathVariable String period, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(periodService.reopen(period, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
