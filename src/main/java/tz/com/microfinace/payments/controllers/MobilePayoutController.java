package tz.com.microfinace.payments.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.RequiresStepUp;
import tz.com.microfinace.payments.services.MobilePayouts;

import java.util.UUID;

/** Mobile-money payouts in progress and the dead-letter list (BP-35 outbound). */
@Tag(name = "Mobile Payout Controller", description = "Payouts to customers' wallets: in progress, failed, and the decisions on them")
@RestController
@RequestMapping("/api/payments/payouts")
@RequiredArgsConstructor
public class MobilePayoutController {
    private final MobilePayouts payouts;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Open payouts", description = "Requested, sent, and in the dead-letter list waiting for a decision")
    @Permission(name = "View Mobile Payouts", code = "VIEW_MOBILE_PAYOUTS")
    @GetMapping
    public ResponseEntity<?> open(Authentication a) {
        return apiResponseUtil.getResponse(payouts.open(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Decide a dead-letter payout", description = "RETRY, PAID_ELSEWHERE (with the account the money left from) or CANCEL (withdrawals only)")
    @Permission(name = "Decide Mobile Payout", code = "DECIDE_MOBILE_PAYOUT")
    @RequiresStepUp
    @PostMapping("/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody MobilePayouts.Decision body, Authentication a) {
        return apiResponseUtil.getResponse(payouts.decide(id, body, ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
