package tz.com.microfinace.auth.controllers;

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
import tz.com.microfinace.auth.dto.MfaCodeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.MfaService;

import java.util.Map;

/** The signed-in user's own second factor: status, add or replace the authenticator app, new recovery codes (FR-IAM-01). */
@Tag(name = "MFA Profile Controller", description = "Authenticator app setup and recovery codes for the signed-in user")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/profile/mfa")
public class MfaProfileController {
    private final MfaService mfaService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "My MFA status")
    @Permission(name = "View My MFA", code = "VIEW_MY_MFA", exempted = true)
    @GetMapping
    public ResponseEntity<?> status(Authentication authentication) {
        return apiResponseUtil.getResponse(mfaService.status(ctx(authentication).userId()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add or replace the authenticator app", description = "Returns the secret and the otpauth link to scan; confirm with its first code")
    @Permission(name = "Set Up My Authenticator", code = "SETUP_MY_AUTHENTICATOR", exempted = true)
    @PostMapping("/authenticator")
    public ResponseEntity<?> setup(Authentication authentication) {
        return apiResponseUtil.getResponse(mfaService.setup(ctx(authentication).userId()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Confirm the authenticator app", description = "Its first code; returns new recovery codes once and signs out other sessions")
    @Permission(name = "Confirm My Authenticator", code = "CONFIRM_MY_AUTHENTICATOR", exempted = true)
    @PostMapping("/authenticator/confirm")
    public ResponseEntity<?> confirm(@Valid @RequestBody MfaCodeRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(Map.of("recoveryCodes", mfaService.confirm(ctx(authentication).userId(), request.code())),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "New recovery codes", description = "With a current authenticator code; the previous codes stop working")
    @Permission(name = "Renew My Recovery Codes", code = "RENEW_MY_RECOVERY_CODES", exempted = true)
    @PostMapping("/recovery-codes")
    public ResponseEntity<?> recoveryCodes(@Valid @RequestBody MfaCodeRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(Map.of("recoveryCodes", mfaService.newRecoveryCodes(ctx(authentication).userId(), request.code())),
                ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
