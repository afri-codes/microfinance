package tz.com.microfinace.bnpl.controllers;

import afriSecurity.annotations.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.bnpl.entities.BnplCheckout;
import tz.com.microfinace.bnpl.entities.BnplMerchant;
import tz.com.microfinace.bnpl.services.Bnpl;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.services.AuthorizationServer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The BNPL merchant API (BP-69): the merchant's checkout or point-of-sale system, signed in with its own client
 * credentials (private_key_jwt, DPoP-bound token, scope bnpl:merchant), at one institution. Not behind a staff or
 * customer session: the client token is the authorisation.
 */
@Tag(name = "BNPL Merchant API", description = "Checkouts (code and QR), status, cancel, refunds; client credentials with DPoP")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/bnpl/v1/{institution}/checkouts")
public class BnplMerchantApiController {
    static final String SCOPE = "bnpl:merchant";
    private final AuthorizationServer as;
    private final Bnpl service;

    @Operation(summary = "Create a checkout", description = "Order reference, amount, description; returns the code and the QR payload for the customer")
    @Permission(name = "BNPL Merchant Checkout", code = "BNPL_MERCHANT_CHECKOUT", exempted = true)
    @PostMapping
    public ResponseEntity<?> create(@PathVariable String institution, @RequestBody Bnpl.CheckoutRequest body, @RequestHeader(value = "Authorization", required = false) String auth,
                                    @RequestHeader(value = "DPoP", required = false) String dpop) {
        BnplMerchant m = merchant(institution, auth, dpop, "POST", "");
        return ResponseEntity.status(201).body(view(institution, service.createCheckout(m, body)));
    }

    @Operation(summary = "A checkout", description = "CREATED, APPROVED (with the plan), DECLINED, CANCELLED or EXPIRED, and what was refunded")
    @Permission(name = "BNPL Merchant Checkout Status", code = "BNPL_MERCHANT_CHECKOUT_STATUS", exempted = true)
    @GetMapping("/{id}")
    public Object get(@PathVariable String institution, @PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String auth,
                      @RequestHeader(value = "DPoP", required = false) String dpop) {
        return view(institution, service.merchantCheckout(merchant(institution, auth, dpop, "GET", "/" + id), id));
    }

    @Operation(summary = "Cancel a checkout the customer has not accepted")
    @Permission(name = "BNPL Merchant Checkout Cancel", code = "BNPL_MERCHANT_CHECKOUT_CANCEL", exempted = true)
    @PostMapping("/{id}/cancel")
    public Object cancel(@PathVariable String institution, @PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String auth,
                         @RequestHeader(value = "DPoP", required = false) String dpop) {
        return view(institution, service.cancel(merchant(institution, auth, dpop, "POST", "/" + id + "/cancel"), id));
    }

    @Operation(summary = "Refund all or part of a purchase", description = "Amount, reason, your refund reference (idempotent); reduces the customer's plan")
    @Permission(name = "BNPL Merchant Refund", code = "BNPL_MERCHANT_REFUND", exempted = true)
    @PostMapping("/{id}/refunds")
    public Object refund(@PathVariable String institution, @PathVariable UUID id, @RequestBody Bnpl.RefundRequest body,
                         @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return service.refund(merchant(institution, auth, dpop, "POST", "/" + id + "/refunds"), id, body);
    }

    private BnplMerchant merchant(String institution, String auth, String dpop, String method, String rest) {
        ApiClient client = as.clientAccess(auth, dpop, method, as.publicUrl("/api/public/bnpl/v1/" + institution + "/checkouts" + rest), SCOPE);
        as.requireEnvironment(client, institution);
        return service.merchantOf(as.institution(institution), client);
    }

    private static Map<String, Object> view(String institution, BnplCheckout c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("checkoutId", c.getId());
        out.put("orderRef", c.getOrderRef());
        out.put("code", c.getCode());
        out.put("qr", "MFBNPL:" + institution.toUpperCase() + ":" + c.getCode());
        out.put("amount", c.getAmount());
        out.put("currency", c.getCurrency());
        out.put("status", c.getStatus());
        out.put("expiresAt", c.getExpiresAt());
        out.put("planNo", c.getLoanNo());
        out.put("instalments", c.getTenure());
        out.put("refunded", c.getRefunded());
        return out;
    }
}
