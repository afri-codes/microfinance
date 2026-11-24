package tz.com.microfinace.privacy.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.privacy.dto.ConsentDtos.ConsentRequest;
import tz.com.microfinace.privacy.dto.ConsentDtos.PurposeRequest;
import tz.com.microfinace.privacy.dto.ConsentDtos.TextRequest;
import tz.com.microfinace.privacy.services.ConsentService;

import java.util.UUID;

/** Consent ledger (BP-48, FR-CUS-05, API /customers/{id}/consents): purposes, texts, a customer's grants and withdrawals. */
@Tag(name = "Consent Controller", description = "Consent per purpose with text version, channel and evidence; purposes and versioned texts")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/privacy")
public class ConsentController {
    private final ConsentService consentService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "A customer's consents", description = "Current state per purpose: allowed, expired, renewal due")
    @Permission(name = "View Customer Consents", code = "VIEW_CUSTOMER_CONSENTS")
    @GetMapping("/customers/{customerId}/consents")
    public ResponseEntity<?> states(@PathVariable UUID customerId, Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.states(customerId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record a consent decision", description = "GRANT, REFUSE or WITHDRAW, with channel and evidence")
    @Permission(name = "Manage Customer Consent", code = "MANAGE_CUSTOMER_CONSENT")
    @PostMapping("/customers/{customerId}/consents")
    public ResponseEntity<?> record(@PathVariable UUID customerId, @Valid @RequestBody ConsentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.record(customerId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Consent history", description = "Every grant, refusal and withdrawal with text version, channel and time (for auditors)")
    @Permission(name = "View Consent History", code = "VIEW_CONSENT_HISTORY")
    @GetMapping("/customers/{customerId}/consents/history")
    public ResponseEntity<?> history(@PathVariable UUID customerId, Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.history(customerId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Consent purposes", description = "With their texts per language and version")
    @Permission(name = "View Consent Purposes", code = "VIEW_CONSENT_PURPOSES")
    @GetMapping("/consent-purposes")
    public ResponseEntity<?> purposes(Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.purposes(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add a purpose")
    @Permission(name = "Create Consent Purpose", code = "CREATE_CONSENT_PURPOSE")
    @PostMapping("/consent-purposes")
    public ResponseEntity<?> createPurpose(@Valid @RequestBody PurposeRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.createPurpose(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "New text version", description = "material=true asks every customer who agreed to an earlier version again")
    @Permission(name = "Publish Consent Text", code = "PUBLISH_CONSENT_TEXT")
    @PostMapping("/consent-purposes/{code}/texts")
    public ResponseEntity<?> addText(@PathVariable String code, @Valid @RequestBody TextRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(consentService.addText(code, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
