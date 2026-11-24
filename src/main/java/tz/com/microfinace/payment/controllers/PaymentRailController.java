package tz.com.microfinace.payment.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;

import java.util.List;
import java.util.UUID;
import tz.com.microfinace.payment.entities.PaymentOrder;
import tz.com.microfinace.payment.services.InboundService;
import tz.com.microfinace.payment.services.PayoutService;

/** Bank and instant-payment rails (BP-58): settings, payouts with confirmation of payee, statements. */
@Tag(name = "Payment Rail Controller", description = "Rail settings, payment orders with confirmation of payee, ISO 20022 statements")
@RestController
@RequiredArgsConstructor
public class PaymentRailController {
    private final PayoutService payoutService;
    private final InboundService inboundService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record ReasonRequest(String reason) {
    }

    @Operation(summary = "Rail settings", description = "Scheme, endpoint, own BIC and account, name-match thresholds")
    @Permission(name = "View Payment Rail", code = "VIEW_PAYMENT_RAIL")
    @GetMapping("/api/payment-rail/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(payoutService.settings(ctx(a)));
    }

    @Operation(summary = "Set up the rail", description = "The shared signing secret goes to Vault and is never returned")
    @Permission(name = "Configure Payment Rail", code = "CONFIGURE_PAYMENT_RAIL")
    @PutMapping("/api/payment-rail/settings")
    public ResponseEntity<?> configure(@RequestBody PayoutService.SettingsRequest r, Authentication a) {
        return ok(payoutService.configure(r, ctx(a)));
    }

    @Operation(summary = "Import a camt.054 or camt.053", description = "Matches payouts, applies credits, lists breaks (step 6)")
    @Permission(name = "Import Rail Statement", code = "IMPORT_RAIL_STATEMENT")
    @PostMapping(value = "/api/payment-rail/statements", consumes = {"application/xml", "text/xml", "text/plain"})
    public ResponseEntity<?> statement(@RequestBody String xml, Authentication a) {
        return ok(inboundService.statement(xml, ctx(a)));
    }

    @Operation(summary = "Prepare a payout and confirm the payee", description = "MATCH is ready; CLOSE_MATCH is held for the customer's confirmation; NO_MATCH is blocked")
    @Permission(name = "Create Payment Order", code = "CREATE_PAYMENT_ORDER")
    @PostMapping("/api/payment-orders")
    public ResponseEntity<?> create(@RequestBody PayoutService.PayeeRequest r, Authentication a) {
        return ok(payoutService.create(r, ctx(a)));
    }

    @Operation(summary = "Payment orders", description = "By status")
    @Permission(name = "View Payment Orders", code = "VIEW_PAYMENT_ORDERS")
    @GetMapping("/api/payment-orders")
    public ResponseEntity<?> list(@RequestParam(required = false) List<PaymentOrder.Status> status, Authentication a) {
        return ok(payoutService.orders(status, ctx(a)));
    }

    @Operation(summary = "A payment order", description = "With the pacs.008 sent and the pacs.002 received")
    @Permission(name = "View Payment Order", code = "VIEW_PAYMENT_ORDER")
    @GetMapping("/api/payment-orders/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(payoutService.get(id, ctx(a)));
    }

    @Operation(summary = "Correct the payee", description = "Checked again with the scheme")
    @Permission(name = "Correct Payment Payee", code = "CORRECT_PAYMENT_PAYEE")
    @PutMapping("/api/payment-orders/{id}/payee")
    public ResponseEntity<?> correct(@PathVariable UUID id, @RequestBody PayoutService.PayeeRequest r, Authentication a) {
        return ok(payoutService.correct(id, r, ctx(a)));
    }

    @Operation(summary = "Confirmed with the customer: request the override", description = "Close match only; with how the customer confirmed")
    @Permission(name = "Request Payee Override", code = "REQUEST_PAYEE_OVERRIDE")
    @PostMapping("/api/payment-orders/{id}/override")
    public ResponseEntity<?> override(@PathVariable UUID id, @RequestBody ReasonRequest r, Authentication a) {
        return ok(payoutService.requestOverride(id, r.reason(), ctx(a)));
    }

    @Operation(summary = "Approve the override", description = "A checker, not the officer who asked")
    @Permission(name = "Approve Payee Override", code = "APPROVE_PAYEE_OVERRIDE")
    @PostMapping("/api/payment-orders/{id}/override/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return ok(payoutService.approveOverride(id, ctx(a)));
    }

    @Operation(summary = "Send again", description = "After a corrected rejection or a failed send")
    @Permission(name = "Resend Payment Order", code = "RESEND_PAYMENT_ORDER")
    @PostMapping("/api/payment-orders/{id}/resend")
    public ResponseEntity<?> resend(@PathVariable UUID id, Authentication a) {
        return ok(payoutService.resend(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
