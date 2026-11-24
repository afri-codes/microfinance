package tz.com.microfinace.openBanking.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.openBanking.services.*;

import java.util.*;
import tz.com.microfinace.openBanking.entities.ApiClient;

/** Platform staff: partners, clients, conformance, usage and deprecations (BP-60 onboarding). */
@Tag(name = "Open Banking Admin Controller", description = "Partner due diligence, sandbox and production, clients, conformance, usage, deprecations")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/platform/open-banking")
public class OpenBankingAdminController {
    private final PartnerService partners;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record AdmitRequest(String dueDiligence, String contractRef) {
    }

    public record ReasonRequest(String reason) {
    }

    @Operation(summary = "Partners")
    @Permission(name = "View API Partners", code = "VIEW_API_PARTNERS")
    @GetMapping("/partners")
    public ResponseEntity<?> list() {
        return ok(partners.partners());
    }

    @Operation(summary = "Admit to the sandbox", description = "Due diligence and signed contract recorded")
    @Permission(name = "Admit API Partner", code = "ADMIT_API_PARTNER")
    @PostMapping("/partners/{id}/sandbox")
    public ResponseEntity<?> admit(@PathVariable UUID id, @RequestBody AdmitRequest r, Authentication a) {
        return ok(partners.admitToSandbox(id, r.dueDiligence(), r.contractRef(), ctx(a)));
    }

    @Operation(summary = "Promote to production", description = "A sandbox client passed conformance; a second platform user")
    @Permission(name = "Promote API Partner", code = "PROMOTE_API_PARTNER")
    @PostMapping("/partners/{id}/production")
    public ResponseEntity<?> promote(@PathVariable UUID id, Authentication a) {
        return ok(partners.promote(id, ctx(a)));
    }

    @Operation(summary = "Suspend a partner", description = "All its clients stop at once")
    @Permission(name = "Suspend API Partner", code = "SUSPEND_API_PARTNER")
    @PostMapping("/partners/{id}/suspend")
    public ResponseEntity<?> suspend(@PathVariable UUID id, @RequestBody ReasonRequest r, Authentication a) {
        return ok(partners.suspend(id, r.reason(), ctx(a)));
    }

    @Operation(summary = "Register a client", description = "JWKS, redirect URIs, scopes, webhook; the webhook secret is returned once")
    @Permission(name = "Register API Client", code = "REGISTER_API_CLIENT")
    @PostMapping("/partners/{id}/clients")
    public ResponseEntity<?> register(@PathVariable UUID id, @RequestBody PartnerService.ClientRequest r, Authentication a) {
        return ok(partners.register(id, r, ctx(a)));
    }

    @Operation(summary = "Clients of a partner")
    @Permission(name = "View API Clients", code = "VIEW_API_CLIENTS")
    @GetMapping("/partners/{id}/clients")
    public ResponseEntity<?> clients(@PathVariable UUID id) {
        return ok(partners.clients(id));
    }

    @Operation(summary = "Run the conformance suite for a client")
    @Permission(name = "Run API Conformance", code = "RUN_API_CONFORMANCE")
    @PostMapping("/clients/{clientId}/conformance")
    public ResponseEntity<?> conformance(@PathVariable String clientId, Authentication a) {
        return ok(partners.conformance(clientId, ctx(a)));
    }

    @Operation(summary = "Usage of a client", description = "Calls and refusals")
    @Permission(name = "View API Usage", code = "VIEW_API_USAGE")
    @GetMapping("/clients/{clientId}/usage")
    public ResponseEntity<?> usage(@PathVariable String clientId) {
        return ok(partners.usage(clientId));
    }

    @Operation(summary = "Announce a deprecation", description = "At least twelve months' notice")
    @Permission(name = "Deprecate API Version", code = "DEPRECATE_API_VERSION")
    @PostMapping("/deprecations")
    public ResponseEntity<?> deprecate(@RequestBody PartnerService.DeprecationRequest r, Authentication a) {
        return ok(partners.deprecate(r, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
