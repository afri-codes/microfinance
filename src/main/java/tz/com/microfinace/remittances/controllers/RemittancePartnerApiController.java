package tz.com.microfinace.remittances.controllers;

import afriSecurity.annotations.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.services.AuthorizationServer;
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.services.Remittances;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The remittance partner API (BP-59): a licensed partner, signed in with its own client credentials (private_key_jwt,
 * DPoP-bound token, scope remittances:partner), sends inbound remittances with the R.16 data, answers requests for
 * information and reports the outcome of outbound ones. A screening hold is shown as PROCESSING (no tipping-off).
 */
@Tag(name = "Remittance Partner API", description = "Inbound remittances with R.16 data, information requested, outbound outcomes; client credentials with DPoP")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/remittances/v1/{institution}")
public class RemittancePartnerApiController {
    static final String SCOPE = "remittances:partner";
    private final AuthorizationServer as;
    private final Remittances service;

    public record Information(Remittances.Party originator, Remittances.Party beneficiary) {
    }

    public record Outcome(Boolean paid, String reason) {
    }

    @Operation(summary = "Send an inbound remittance", description = "Reference (idempotent), amount, currency, originator, beneficiary (account or loan number), instruction")
    @Permission(name = "Remittance Partner Inbound", code = "REMITTANCE_PARTNER_INBOUND", exempted = true)
    @PostMapping("/inbound")
    public ResponseEntity<?> inbound(@PathVariable String institution, @RequestBody Remittances.Inbound body, @RequestHeader(value = "Authorization", required = false) String auth,
                                     @RequestHeader(value = "DPoP", required = false) String dpop) {
        RemittancePartner p = partner(institution, auth, dpop, "POST", "/inbound");
        return ResponseEntity.status(201).body(view(service.receive(p, body)));
    }

    @Operation(summary = "An inbound remittance's status")
    @Permission(name = "Remittance Partner Inbound Status", code = "REMITTANCE_PARTNER_INBOUND_STATUS", exempted = true)
    @GetMapping("/inbound/{reference}")
    public Object status(@PathVariable String institution, @PathVariable String reference, @RequestHeader(value = "Authorization", required = false) String auth,
                         @RequestHeader(value = "DPoP", required = false) String dpop) {
        return view(service.partnerView(partner(institution, auth, dpop, "GET", "/inbound/" + reference), reference, Remittance.Direction.INBOUND));
    }

    @Operation(summary = "Answer a request for information", description = "The originator and/or beneficiary, complete")
    @Permission(name = "Remittance Partner Information", code = "REMITTANCE_PARTNER_INFORMATION", exempted = true)
    @PostMapping("/inbound/{reference}/information")
    public Object information(@PathVariable String institution, @PathVariable String reference, @RequestBody Information body,
                              @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return view(service.supplement(partner(institution, auth, dpop, "POST", "/inbound/" + reference + "/information"), reference, body.originator(), body.beneficiary()));
    }

    @Operation(summary = "Report the outcome of an outbound remittance", description = "paid true, or false with the reason (the customer is refunded)")
    @Permission(name = "Remittance Partner Outcome", code = "REMITTANCE_PARTNER_OUTCOME", exempted = true)
    @PostMapping("/outbound/{reference}/outcome")
    public Object outcome(@PathVariable String institution, @PathVariable String reference, @RequestBody Outcome body,
                          @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return view(service.outcome(partner(institution, auth, dpop, "POST", "/outbound/" + reference + "/outcome"), reference, Boolean.TRUE.equals(body.paid()), body.reason()));
    }

    private RemittancePartner partner(String institution, String auth, String dpop, String method, String rest) {
        ApiClient client = as.clientAccess(auth, dpop, method, as.publicUrl("/api/public/remittances/v1/" + institution + rest), SCOPE);
        as.requireEnvironment(client, institution);
        return service.partnerOf(as.institution(institution), client);
    }

    private static Map<String, Object> view(Remittances.View v) {
        Remittance m = v.remittance();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reference", m.getReference());
        out.put("remittanceNo", m.getRemittanceNo());
        out.put("direction", m.getDirection());
        out.put("amount", m.getAmount());
        out.put("currency", m.getCurrency());
        out.put("status", m.getStatus() == Remittance.Status.HELD_SCREENING ? "PROCESSING" : m.getStatus());
        if (m.getStatus() == Remittance.Status.HELD_INFORMATION) out.put("missing", m.getMissingData());
        if (m.getStatus() == Remittance.Status.CREDITED) {
            out.put("creditedAmount", m.getSettledAmount());
            out.put("creditedCurrency", m.getSettledCurrency());
        }
        return out;
    }
}
