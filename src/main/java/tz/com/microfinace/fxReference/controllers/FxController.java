package tz.com.microfinace.fxReference.controllers;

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
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fxReference.services.FxService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** FX rates (BP-53, API /fx-rates): platform treasury loads and approves rates; institutions read them and set their spread. */
@Tag(name = "FX Controller", description = "Daily FX rates with source checks and approval; conversion; the institution's spread")
@RestController
@RequiredArgsConstructor
public class FxController {
    private final FxService fxService;
    private final tz.com.microfinace.fxReference.services.RateFeed rateFeed;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Submit a rate", description = "From a source (CENTRAL_BANK, MARKET) or MANUAL; published when two sources agree within tolerance")
    @Permission(name = "Submit FX Rate", code = "SUBMIT_FX_RATE")
    @PostMapping("/api/platform/fx-rates")
    public ResponseEntity<?> submit(@RequestBody FxService.QuoteRequest request, Authentication a) {
        return apiResponseUtil.getResponse(fxService.submit(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Load the rate feeds now", description = "Same as the daily job: each configured source's rates submitted as its quotes")
    @Permission(name = "Run FX Rate Feed", code = "RUN_FX_RATE_FEED")
    @PostMapping("/api/platform/fx-rates/feed")
    public ResponseEntity<?> feed(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (!rateFeed.configured()) {
            throw new afriUtils.responses.AfriException("No rate feed is configured (fx.feeds)", ResponseEnum.VALIDATION_ERROR);
        }
        return apiResponseUtil.getResponse(rateFeed.load(date == null ? LocalDate.now() : date), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Rates waiting for approval")
    @Permission(name = "View Pending FX Rates", code = "VIEW_PENDING_FX_RATES")
    @GetMapping("/api/platform/fx-rates/pending")
    public ResponseEntity<?> pending() {
        return apiResponseUtil.getResponse(fxService.pending(), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a rate", description = "By someone other than whoever submitted it")
    @Permission(name = "Approve FX Rate", code = "APPROVE_FX_RATE")
    @PostMapping("/api/platform/fx-rates/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(fxService.decide(id, true, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a rate")
    @Permission(name = "Reject FX Rate", code = "REJECT_FX_RATE")
    @PostMapping("/api/platform/fx-rates/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(fxService.decide(id, false, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Rates of a day", description = "Default today; with status")
    @Permission(name = "View FX Rates", code = "VIEW_FX_RATES")
    @GetMapping("/api/fx-rates")
    public ResponseEntity<?> rates(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return apiResponseUtil.getResponse(fxService.rates(date), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Convert", description = "At the published mid rate and, for customers, the institution's spread")
    @Permission(name = "Convert Currency", code = "CONVERT_CURRENCY")
    @GetMapping("/api/fx-rates/convert")
    public ResponseEntity<?> convert(@RequestParam BigDecimal amount, @RequestParam String from, @RequestParam String to,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication a) {
        AuthContext c = ctx(a);
        return apiResponseUtil.getResponse(fxService.convert(c.tenantId(), date == null ? LocalDate.now() : date, amount, from, to), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "The institution's FX settings")
    @Permission(name = "View FX Settings", code = "VIEW_FX_SETTINGS")
    @GetMapping("/api/fx-settings")
    public ResponseEntity<?> settings(Authentication a) {
        return apiResponseUtil.getResponse(fxService.settings(ctx(a).tenantId()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update the FX settings", description = "Spread percent; gain and loss accounts")
    @Permission(name = "Update FX Settings", code = "UPDATE_FX_SETTINGS")
    @PutMapping("/api/fx-settings")
    public ResponseEntity<?> updateSettings(@RequestBody Map<String, String> body, Authentication a) {
        return apiResponseUtil.getResponse(fxService.updateSettings(new BigDecimal(body.get("spreadPercent")), body.get("gainAccount"),
                body.get("lossAccount"), ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
