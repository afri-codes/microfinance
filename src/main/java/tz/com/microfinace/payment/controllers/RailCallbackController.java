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
import tz.com.microfinace.payment.services.InboundService;
import tz.com.microfinace.payment.services.PayoutService;
import tz.com.microfinace.payment.services.RailSigner;
import tz.com.microfinace.tenant.services.TenantService;

/** What the scheme sends the institution (BP-58): credits (pacs.008) and late status reports (pacs.002), each signed. */
@Tag(name = "Rail Callback Controller", description = "Scheme callbacks: inbound credit transfers and status reports, verified by signature")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/payment-rail/v1/{institution}")
public class RailCallbackController {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.fraud.services.FraudSignals fraudSignals;

    private final InboundService inboundService;
    private final PayoutService payoutService;
    private final RailSigner signer;
    private final TenantService tenantService;
    private final ApiResponseUtil apiResponseUtil;

    @Operation(summary = "Inbound credit transfers (pacs.008)", description = "Routed by the payment reference; header X-Signature")
    @Permission(name = "Rail Inbound Credit", code = "RAIL_INBOUND_CREDIT", exempted = true)
    @PostMapping(value = "/pacs008", consumes = {"application/xml", "text/xml", "text/plain"})
    public ResponseEntity<?> credit(@PathVariable String institution, @RequestBody String xml, @RequestHeader(value = "X-Signature", required = false) String signature) {
        UUID tenantId = verified(institution, xml, signature);
        return apiResponseUtil.getResponse(inboundService.credits(tenantId, xml).stream().map(c -> c.getEndToEndId() + " " + c.getStatus()).toList(), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Status report (pacs.002)", description = "For schemes that answer later; header X-Signature")
    @Permission(name = "Rail Status Report", code = "RAIL_STATUS_REPORT", exempted = true)
    @PostMapping(value = "/pacs002", consumes = {"application/xml", "text/xml", "text/plain"})
    public ResponseEntity<?> status(@PathVariable String institution, @RequestBody String xml, @RequestHeader(value = "X-Signature", required = false) String signature) {
        UUID tenantId = verified(institution, xml, signature);
        return apiResponseUtil.getResponse(payoutService.statusReport(tenantId, xml), ResponseEnum.SUCCESS);
    }

    private UUID verified(String institution, String body, String signature) {
        UUID tenantId = tenantService.activeIdByCode(institution).orElseThrow(() -> new AfriException("Unknown institution", ResponseEnum.AUTH_ERROR));
        if (!signer.verify(tenantId, body, signature)) {
            if (fraudSignals != null) fraudSignals.callbackRejected(tenantId, "payment-rail", signature == null ? "no signature" : "signature mismatch"); // BP-39
            throw new AfriException("The message signature is not valid", ResponseEnum.AUTH_ERROR);
        }
        return tenantId;
    }
}
