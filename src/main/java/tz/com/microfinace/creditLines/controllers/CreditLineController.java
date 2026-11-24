package tz.com.microfinace.creditLines.controllers;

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
import tz.com.microfinace.creditLines.services.CreditLines;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Revolving credit lines (BP-68): staff set them up, review them and take money in and out; customers draw by app or USSD. */
@Tag(name = "Credit Line Controller", description = "Revolving credit lines: proposal, approval, drawdowns, repayments, statements, reviews")
@RestController
@RequiredArgsConstructor
public class CreditLineController {
    private final CreditLines service;
    private final CustomerAuthService customerAuth;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record CustomerDrawdown(BigDecimal amount, String pin, String reference) {
    }

    @Operation(summary = "Credit lines")
    @Permission(name = "View Credit Lines", code = "VIEW_CREDIT_LINES")
    @GetMapping("/api/credit-lines")
    public ResponseEntity<?> lines(Authentication a) {
        return ok(service.lines(ctx(a)));
    }

    @Operation(summary = "Propose a credit line", description = "Limit, rate, availability, review cycle, minimum payment, statement day, optional auto-repay savings account")
    @Permission(name = "Propose Credit Line", code = "PROPOSE_CREDIT_LINE")
    @PostMapping("/api/credit-lines")
    public ResponseEntity<?> propose(@RequestBody CreditLines.ProposeRequest body, Authentication a) {
        return ok(service.propose(body, ctx(a)));
    }

    @Operation(summary = "A credit line", description = "Available, owed, the current statement, transactions, reviews")
    @Permission(name = "View Credit Line", code = "VIEW_CREDIT_LINE")
    @GetMapping("/api/credit-lines/{id}")
    public ResponseEntity<?> line(@PathVariable UUID id, Authentication a) {
        return ok(service.view(id, ctx(a)));
    }

    @Operation(summary = "Approve or decline a proposed line", description = "By someone other than the proposing officer")
    @Permission(name = "Approve Credit Line", code = "APPROVE_CREDIT_LINE")
    @PostMapping("/api/credit-lines/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Map<String, Object> body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.get("approve")), (String) body.get("reason"), ctx(a)));
    }

    @Operation(summary = "Draw down", description = "Mobile money or bank; AML and fraud checks run first")
    @Permission(name = "Draw Down Credit Line", code = "DRAW_DOWN_CREDIT_LINE")
    @PostMapping("/api/credit-lines/{id}/drawdowns")
    public ResponseEntity<?> drawdown(@PathVariable UUID id, @RequestBody CreditLines.MoneyRequest body, Authentication a) {
        return ok(service.drawdown(id, body, ctx(a)));
    }

    @Operation(summary = "Repay", description = "Mobile money, bank or SAVINGS_OFFSET from the linked savings account; interest first")
    @Permission(name = "Repay Credit Line", code = "REPAY_CREDIT_LINE")
    @PostMapping("/api/credit-lines/{id}/repayments")
    public ResponseEntity<?> repay(@PathVariable UUID id, @RequestBody CreditLines.MoneyRequest body, Authentication a) {
        return ok(service.repay(id, body, ctx(a)));
    }

    @Operation(summary = "Lines due for review")
    @Permission(name = "View Credit Line Reviews Due", code = "VIEW_CREDIT_LINE_REVIEWS_DUE")
    @GetMapping("/api/credit-lines/reviews-due")
    public ResponseEntity<?> reviewsDue(Authentication a) {
        return ok(service.reviewsDue(ctx(a)));
    }

    @Operation(summary = "What the behaviour suggests", description = "Missed minimums, days past due, use of the limit")
    @Permission(name = "Recommend Credit Line Review", code = "RECOMMEND_CREDIT_LINE_REVIEW")
    @GetMapping("/api/credit-lines/{id}/recommendation")
    public ResponseEntity<?> recommend(@PathVariable UUID id, Authentication a) {
        return ok(service.recommend(id, ctx(a)));
    }

    @Operation(summary = "Review the limit", description = "INCREASE, DECREASE, KEEP, FREEZE or CLOSE; not by the line's officer")
    @Permission(name = "Review Credit Line", code = "REVIEW_CREDIT_LINE")
    @PostMapping("/api/credit-lines/{id}/reviews")
    public ResponseEntity<?> review(@PathVariable UUID id, @RequestBody CreditLines.ReviewDecision body, Authentication a) {
        return ok(service.review(id, body, ctx(a)));
    }

    @Operation(summary = "Close a repaid line")
    @Permission(name = "Close Credit Line", code = "CLOSE_CREDIT_LINE")
    @PostMapping("/api/credit-lines/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(service.close(id, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "My credit line (customer)")
    @Permission(name = "Customer Credit Line", code = "CUSTOMER_CREDIT_LINE", exempted = true)
    @GetMapping("/api/customer/v1/me/credit-line")
    public ResponseEntity<?> mine(Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.viewOfCustomer(c.getTenantId(), c.getCustomerId()).orElse(null));
    }

    @Operation(summary = "Draw from my credit line (customer)", description = "With the PIN; paid to my mobile money")
    @Permission(name = "Customer Credit Line Drawdown", code = "CUSTOMER_CREDIT_LINE_DRAWDOWN", exempted = true)
    @PostMapping("/api/customer/v1/me/credit-line/drawdowns")
    public ResponseEntity<?> myDrawdown(@RequestBody CustomerDrawdown body, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        customerAuth.checkPin(c, body == null ? null : body.pin());
        return ok(service.drawdownByCustomer(c.getTenantId(), c.getCustomerId(),
                new CreditLines.MoneyRequest(body.amount(), Channel.MOBILE_MONEY, body.reference(), "APP")));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
