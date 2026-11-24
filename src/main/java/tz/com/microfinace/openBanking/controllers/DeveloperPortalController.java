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

/** The developer portal's API (BP-60): apply as a partner; the API catalogue with scopes, versions and deprecations. */
@Tag(name = "Developer Portal Controller", description = "Partner application and the API catalogue")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/developer/v1")
public class DeveloperPortalController {
    private final PartnerService partners;
    private final AuthorizationServer as;
    private final ApiResponseUtil apiResponseUtil;

    @Operation(summary = "Apply as a partner", description = "Followed by due diligence and a contract")
    @Permission(name = "Apply API Partner", code = "APPLY_API_PARTNER", exempted = true)
    @PostMapping("/applications")
    public ResponseEntity<?> apply(@RequestBody PartnerService.Application r) {
        var p = partners.apply(r);
        return apiResponseUtil.getResponse(Map.of("applicationId", p.getId(), "status", p.getStatus()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "API catalogue", description = "Endpoints, scopes, security profile, versions and deprecation notices")
    @Permission(name = "API Catalogue", code = "API_CATALOGUE", exempted = true)
    @GetMapping("/apis")
    public ResponseEntity<?> apis() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issuer", as.issuer());
        m.put("metadata", as.issuer() + "/.well-known/oauth-authorization-server");
        m.put("securityProfile", "FAPI 2.0: PAR, PKCE S256, private_key_jwt (ES256), DPoP-bound tokens (ES256)");
        m.put("version", "v1");
        m.put("endpoints", List.of(Map.of("method", "GET", "path", "/accounts", "scope", "accounts:read"),
                Map.of("method", "GET", "path", "/accounts/{id}/balances", "scope", "balances:read"),
                Map.of("method", "GET", "path", "/accounts/{id}/transactions", "scope", "transactions:read"),
                Map.of("method", "GET", "path", "/loans/{id}", "scope", "loans:read")));
        m.put("webhooks", Map.of("events", List.of("consent.revoked", "conformance.test"), "signature", "Webhook-Signature: sha256=HMAC-SHA256(secret, timestamp + '.' + body)"));
        m.put("deprecations", partners.deprecations());
        return apiResponseUtil.getResponse(m, ResponseEnum.SUCCESS);
    }
}
