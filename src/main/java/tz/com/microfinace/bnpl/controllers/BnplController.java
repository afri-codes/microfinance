package tz.com.microfinace.bnpl.controllers;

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
import tz.com.microfinace.bnpl.entities.BnplMerchant;
import tz.com.microfinace.bnpl.entities.BnplSettings;
import tz.com.microfinace.bnpl.services.Bnpl;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;

import java.util.Map;
import java.util.UUID;

/** BNPL (BP-69) for the institution's staff (merchants, limits, settlement) and for the customer in the app (checkouts). */
@Tag(name = "BNPL Controller", description = "Merchants with KYB and discount rates, BNPL limits, checkouts, merchant settlement; the customer's checkout in the app")
@RestController
@RequiredArgsConstructor
public class BnplController {
    private final Bnpl service;
    private final CustomerAuthService customerAuth;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(BnplMerchant.Status status, String reason) {
    }

    public record CustomerAccept(Integer instalments, String pin) {
    }

    @Operation(summary = "BNPL merchants")
    @Permission(name = "View BNPL Merchants", code = "VIEW_BNPL_MERCHANTS")
    @GetMapping("/api/bnpl/merchants")
    public ResponseEntity<?> merchants(Authentication a) {
        return ok(service.merchants(ctx(a)));
    }

    @Operation(summary = "Propose a merchant", description = "KYB documents, partner client, BNPL product, discount rate, largest basket, settlement account")
    @Permission(name = "Propose BNPL Merchant", code = "PROPOSE_BNPL_MERCHANT")
    @PostMapping("/api/bnpl/merchants")
    public ResponseEntity<?> propose(@RequestBody Bnpl.MerchantRequest body, Authentication a) {
        return ok(service.propose(body, ctx(a)));
    }

    @Operation(summary = "A merchant", description = "With what is not yet settled and its settlements")
    @Permission(name = "View BNPL Merchant", code = "VIEW_BNPL_MERCHANT")
    @GetMapping("/api/bnpl/merchants/{id}")
    public ResponseEntity<?> merchant(@PathVariable UUID id, Authentication a) {
        return ok(service.merchantView(id, ctx(a)));
    }

    @Operation(summary = "Approve, reject, suspend or reinstate a merchant", description = "Approval or rejection by someone other than the proposer")
    @Permission(name = "Decide BNPL Merchant", code = "DECIDE_BNPL_MERCHANT")
    @PostMapping("/api/bnpl/merchants/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, body.status(), body.reason(), ctx(a)));
    }

    @Operation(summary = "BNPL limits", description = "First limit, step per plan repaid, cap, open plans, checkout lifetime")
    @Permission(name = "View BNPL Settings", code = "VIEW_BNPL_SETTINGS")
    @GetMapping("/api/bnpl/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(service.settings(ctx(a)));
    }

    @Operation(summary = "Change BNPL limits")
    @Permission(name = "Update BNPL Settings", code = "UPDATE_BNPL_SETTINGS")
    @PutMapping("/api/bnpl/settings")
    public ResponseEntity<?> updateSettings(@RequestBody BnplSettings body, Authentication a) {
        return ok(service.updateSettings(body, ctx(a)));
    }

    @Operation(summary = "Recent checkouts")
    @Permission(name = "View BNPL Checkouts", code = "VIEW_BNPL_CHECKOUTS")
    @GetMapping("/api/bnpl/checkouts")
    public ResponseEntity<?> checkouts(Authentication a) {
        return ok(service.checkouts(ctx(a)));
    }

    @Operation(summary = "Prepare a merchant's settlement", description = "Sales since the last settlement less refunds and the merchant discount")
    @Permission(name = "Prepare BNPL Settlement", code = "PREPARE_BNPL_SETTLEMENT")
    @PostMapping("/api/bnpl/merchants/{id}/settlements")
    public ResponseEntity<?> prepare(@PathVariable UUID id, Authentication a) {
        return ok(service.prepareSettlement(id, ctx(a)));
    }

    @Operation(summary = "Pay a settlement", description = "By someone other than the preparer: Dr merchant payable, Cr bank and merchant discount income")
    @Permission(name = "Pay BNPL Settlement", code = "PAY_BNPL_SETTLEMENT")
    @PostMapping("/api/bnpl/settlements/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.paySettlement(id, body.get("bankReference"), ctx(a)));
    }

    // ---------------------------------------------------------------- the customer

    @Operation(summary = "My BNPL limit (customer)")
    @Permission(name = "Customer BNPL Limit", code = "CUSTOMER_BNPL_LIMIT", exempted = true)
    @GetMapping("/api/customer/v1/me/bnpl")
    public ResponseEntity<?> myLimit(Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.limit(c.getTenantId(), c.getCustomerId()));
    }

    @Operation(summary = "Open a checkout (customer)", description = "By its code or the scanned QR: the limit and the key facts of each plan")
    @Permission(name = "Customer BNPL Checkout", code = "CUSTOMER_BNPL_CHECKOUT", exempted = true)
    @GetMapping("/api/customer/v1/me/bnpl/checkouts/{code}")
    public ResponseEntity<?> open(@PathVariable String code, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.open(c.getTenantId(), c.getCustomerId(), code));
    }

    @Operation(summary = "Accept a plan (customer)", description = "With the PIN, after the key facts")
    @Permission(name = "Customer BNPL Accept", code = "CUSTOMER_BNPL_ACCEPT", exempted = true)
    @PostMapping("/api/customer/v1/me/bnpl/checkouts/{code}/accept")
    public ResponseEntity<?> accept(@PathVariable String code, @RequestBody CustomerAccept body, Authentication a) {
        AuthContext ctx = ctx(a);
        CustomerCredential c = customerAuth.credentialOf(ctx.userId());
        customerAuth.checkPin(c, body == null ? null : body.pin());
        return ok(service.accept(c.getTenantId(), c.getCustomerId(), ctx.userId(), code, body.instalments() == null ? 0 : body.instalments()));
    }

    @Operation(summary = "Decline a checkout (customer)")
    @Permission(name = "Customer BNPL Decline", code = "CUSTOMER_BNPL_DECLINE", exempted = true)
    @PostMapping("/api/customer/v1/me/bnpl/checkouts/{code}/decline")
    public ResponseEntity<?> decline(@PathVariable String code, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.declineByCustomer(c.getTenantId(), c.getCustomerId(), code));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
