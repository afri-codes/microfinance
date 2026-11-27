package tz.com.microfinace.keySecrets.controllers;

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
import tz.com.microfinace.auth.services.RequiresStepUp;
import tz.com.microfinace.keySecrets.entities.VaultToken;
import tz.com.microfinace.keySecrets.services.TokenVault;

import java.util.Map;

/** Tokenisation vault (BP-52): tokens for card numbers, national IDs and account numbers. */
@Tag(name = "Token Vault Controller", description = "Tokenise a sensitive value; detokenise with a stated purpose (audited, rate-limited)")
@RestController
@RequestMapping("/api/vault")
@RequiredArgsConstructor
public class TokenVaultController {
    private final TokenVault vault;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record TokenizeRequest(VaultToken.Kind kind, String value) {
    }

    public record DetokenizeRequest(String token, String purpose) {
    }

    @Operation(summary = "Tokenise a value", description = "The same value gives the same token")
    @Permission(name = "Tokenize Value", code = "TOKENIZE")
    @PostMapping("/tokens")
    public ResponseEntity<?> tokenize(@RequestBody TokenizeRequest body, Authentication a) {
        AuthContext ctx = AuthContext.of(a, authDetailsExtractor);
        if (ctx.tenantId() == null) throw new AfriException("Tokens belong to an institution", ResponseEnum.VALIDATION_ERROR);
        return apiResponseUtil.getResponse(vault.tokenize(ctx.tenantId(), body.kind(), body.value()), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Detokenise", description = "With the purpose; every call is audited and limited per user per hour")
    @Permission(name = "Detokenize Value", code = "DETOKENIZE")
    @RequiresStepUp
    @PostMapping("/detokenize")
    public ResponseEntity<?> detokenize(@RequestBody DetokenizeRequest body, Authentication a) {
        return apiResponseUtil.getResponse(Map.of("value", vault.detokenize(body.token(), body.purpose(), AuthContext.of(a, authDetailsExtractor))), ResponseEnum.SUCCESS);
    }
}
