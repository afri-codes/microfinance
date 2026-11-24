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

/**
 * The open banking API (API spec section 8, FAPI 2.0). OAuth endpoints answer as OAuth does (plain JSON); the
 * resources need a DPoP-bound token and a fresh DPoP proof on every call. Not behind a staff or customer session:
 * the client and the consent are the authorisation.
 */
@Tag(name = "Open Banking Controller", description = "PAR, token (DPoP), accounts, balances, transactions, loans under a customer's consent")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/openbanking/v1")
public class OpenBankingController {
    private final AuthorizationServer as;
    private final OpenBankingApi api;
    private final tz.com.microfinace.openBanking.services.EmbeddedFinance embedded;

    @Operation(summary = "Authorisation server metadata (RFC 8414)")
    @Permission(name = "Open Banking Metadata", code = "OB_METADATA", exempted = true)
    @GetMapping("/.well-known/oauth-authorization-server")
    public Map<String, Object> metadata() {
        String i = as.issuer();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issuer", i);
        m.put("pushed_authorization_request_endpoint", i + "/par");
        m.put("require_pushed_authorization_requests", true);
        m.put("authorization_endpoint", i + "/authorize");
        m.put("token_endpoint", i + "/token");
        m.put("token_endpoint_auth_methods_supported", List.of("private_key_jwt"));
        m.put("token_endpoint_auth_signing_alg_values_supported", List.of("ES256"));
        m.put("dpop_signing_alg_values_supported", List.of("ES256"));
        m.put("code_challenge_methods_supported", List.of("S256"));
        m.put("response_types_supported", List.of("code"));
        m.put("grant_types_supported", List.of("authorization_code", "refresh_token", "client_credentials"));
        m.put("authorization_response_iss_parameter_supported", true);
        TreeSet<String> scopes = new TreeSet<>(AuthorizationServer.SCOPES);
        scopes.addAll(AuthorizationServer.CLIENT_SCOPES);
        m.put("scopes_supported", scopes);
        return m;
    }

    @Operation(summary = "Pushed authorisation request", description = "private_key_jwt; PKCE S256; scope; institution; duration_days")
    @Permission(name = "Open Banking PAR", code = "OB_PAR", exempted = true)
    @PostMapping(value = "/par", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<?> par(@RequestParam MultiValueMap<String, String> form) {
        return ResponseEntity.status(201).body(as.par(form.toSingleValueMap()));
    }

    @Operation(summary = "Token", description = "authorization_code (with code_verifier) or refresh_token; private_key_jwt; DPoP header")
    @Permission(name = "Open Banking Token", code = "OB_TOKEN", exempted = true)
    @PostMapping(value = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<?> token(@RequestParam MultiValueMap<String, String> form, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(as.token(form.toSingleValueMap(), dpop));
    }

    @Operation(summary = "Accounts under the consent", description = "scope accounts:read")
    @Permission(name = "Open Banking Accounts", code = "OB_ACCOUNTS", exempted = true)
    @GetMapping("/accounts")
    public Object accounts(@RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "GET", "/accounts", "accounts:read", api::accounts);
    }

    @Operation(summary = "Balances", description = "scope balances:read")
    @Permission(name = "Open Banking Balances", code = "OB_BALANCES", exempted = true)
    @GetMapping("/accounts/{id}/balances")
    public Object balances(@PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "GET", "/accounts/" + id + "/balances", "balances:read", a -> api.balances(a, id));
    }

    @Operation(summary = "Transactions", description = "scope transactions:read; 90 days, 50 a page")
    @Permission(name = "Open Banking Transactions", code = "OB_TRANSACTIONS", exempted = true)
    @GetMapping("/accounts/{id}/transactions")
    public Object transactions(@PathVariable UUID id, @RequestParam(required = false) String cursor, @RequestHeader(value = "Authorization", required = false) String auth,
                               @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "GET", "/accounts/" + id + "/transactions", "transactions:read", a -> api.transactions(a, id, cursor));
    }

    @Operation(summary = "Loan summary and schedule", description = "scope loans:read")
    @Permission(name = "Open Banking Loan", code = "OB_LOAN", exempted = true)
    @GetMapping("/loans/{id}")
    public Object loan(@PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "GET", "/loans/" + id, "loans:read", a -> api.loan(a, id));
    }

    @Operation(summary = "Embedded finance: submit a loan application", description = "scope origination:write; the institution's staff decide; webhook application.decided")
    @Permission(name = "Open Banking Loan Application", code = "OB_LOAN_APPLICATION", exempted = true)
    @PostMapping("/loan-applications")
    public Object apply(@RequestBody tz.com.microfinace.openBanking.services.EmbeddedFinance.PartnerApplication body,
                        @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "POST", "/loan-applications", tz.com.microfinace.openBanking.services.EmbeddedFinance.SCOPE, a -> embedded.submit(a, body));
    }

    @Operation(summary = "Embedded finance: an application's status", description = "scope origination:write; only the partner's own applications")
    @Permission(name = "Open Banking Loan Application Status", code = "OB_LOAN_APPLICATION_STATUS", exempted = true)
    @GetMapping("/loan-applications/{id}")
    public Object applicationStatus(@PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String auth,
                                    @RequestHeader(value = "DPoP", required = false) String dpop) {
        return api.call(auth, dpop, "GET", "/loan-applications/" + id, tz.com.microfinace.openBanking.services.EmbeddedFinance.SCOPE, a -> embedded.status(a, id));
    }
}
