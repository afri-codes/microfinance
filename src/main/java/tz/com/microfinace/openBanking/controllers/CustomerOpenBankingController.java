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

/** The customer's side (BP-60 steps 2 and 5): approving a third party's request in the app, and the consent dashboard (FR-CHN-05). */
@Tag(name = "Customer Open Banking Controller", description = "Approve or decline a third party's request; view and revoke third-party access")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/v1")
public class CustomerOpenBankingController {
    private final AuthorizationServer as;
    private final ConsentDashboard dashboard;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record DecisionRequest(String requestUri, Boolean approve, List<UUID> resourceIds, String pin) {
    }

    @Operation(summary = "A third party's request", description = "Who, which scopes, how long; and the accounts the customer may share")
    @Permission(name = "Customer Open Banking Request", code = "CUSTOMER_OB_REQUEST", exempted = true)
    @GetMapping("/open-banking/request")
    public ResponseEntity<?> screen(@RequestParam("request_uri") String requestUri, Authentication a) {
        return apiResponseUtil.getResponse(as.screen(requestUri, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve (with PIN and accounts) or decline", description = "Answers the redirect back to the third party")
    @Permission(name = "Customer Open Banking Decision", code = "CUSTOMER_OB_DECISION", exempted = true)
    @PostMapping("/open-banking/request")
    public ResponseEntity<?> decide(@RequestBody DecisionRequest r, Authentication a) {
        return apiResponseUtil.getResponse(as.decide(r.requestUri(), Boolean.TRUE.equals(r.approve()), r.resourceIds(), r.pin(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Third-party access", description = "Who sees what, until when, last used")
    @Permission(name = "Customer Third Party Access", code = "CUSTOMER_THIRD_PARTY_ACCESS", exempted = true)
    @GetMapping("/me/third-party-access")
    public ResponseEntity<?> grants(Authentication a) {
        return apiResponseUtil.getResponse(dashboard.grants(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Revoke a third party's access", description = "Its tokens stop working at once")
    @Permission(name = "Customer Revoke Third Party", code = "CUSTOMER_REVOKE_THIRD_PARTY", exempted = true)
    @DeleteMapping("/me/third-party-access/{consentId}")
    public ResponseEntity<?> revoke(@PathVariable UUID consentId, Authentication a) {
        return apiResponseUtil.getResponse(dashboard.revoke(consentId, ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
