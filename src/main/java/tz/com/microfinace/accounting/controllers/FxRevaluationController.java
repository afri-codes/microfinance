package tz.com.microfinace.accounting.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.accounting.services.FxRevaluation;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.Map;

/** FX revaluation on demand (BP-53 step 4): also runs in every end-of-day; one journal per day. */
@Tag(name = "FX Revaluation Controller", description = "Revalue foreign-currency balances to a day's published rate")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/fx-revaluation")
public class FxRevaluationController {
    private final FxRevaluation fxRevaluation;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Revalue", description = "Default today; the end-of-day does the same for each closed day")
    @Permission(name = "Run FX Revaluation", code = "RUN_FX_REVALUATION")
    @PostMapping
    public ResponseEntity<?> revalue(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication a) {
        AuthContext ctx = AuthContext.of(a, authDetailsExtractor);
        if (ctx.tenantId() == null) throw new AfriException("Institution staff only", ResponseEnum.FORBIDDEN);
        LocalDate day = date == null ? LocalDate.now() : date;
        if (day.isAfter(LocalDate.now())) throw new AfriException("Cannot revalue a future date", ResponseEnum.VALIDATION_ERROR);
        String done = fxRevaluation.revalue(ctx.tenantId(), day, ctx.userId());
        return apiResponseUtil.getResponse(Map.of("date", day, "result", done == null ? "No foreign-currency balances" : done), ResponseEnum.SUCCESS);
    }
}
