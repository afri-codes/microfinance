package tz.com.microfinace.keySecrets.controllers;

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
import tz.com.microfinace.keySecrets.dto.KeyOperationRequest;
import tz.com.microfinace.keySecrets.services.KeyManagementService;

import java.util.Map;
import java.util.UUID;

/** Data key management for platform security staff (BP-52): inventory, overdue rotations, dual-control rotate/destroy, re-wrap. */
@Tag(name = "Key Controller", description = "Per-tenant data keys: inventory, rotation and destruction under dual control, re-wrapping")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/platform/keys")
public class KeyController {
    private final KeyManagementService keyService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Key inventory", description = "Every data key with its status and rotation date; never key material")
    @Permission(name = "View Data Keys", code = "VIEW_DATA_KEYS")
    @GetMapping
    public ResponseEntity<?> keys(Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.keys(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Keys past rotation", description = "Active encryption keys due for rotation (KPI target 0)")
    @Permission(name = "View Overdue Data Keys", code = "VIEW_OVERDUE_DATA_KEYS")
    @GetMapping("/overdue")
    public ResponseEntity<?> overdue(Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.overdue(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a key operation", description = "ROTATE a tenant's encryption key, or DESTROY a terminated tenant's keys")
    @Permission(name = "Request Key Operation", code = "REQUEST_KEY_OPERATION")
    @PostMapping("/operations")
    public ResponseEntity<?> request(@Valid @RequestBody KeyOperationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.request(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Pending key operations")
    @Permission(name = "View Key Operations", code = "VIEW_KEY_OPERATIONS")
    @GetMapping("/operations")
    public ResponseEntity<?> pending(Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.pending(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a key operation", description = "By someone other than the requester; runs at once")
    @Permission(name = "Approve Key Operation", code = "APPROVE_KEY_OPERATION")
    @PostMapping("/operations/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.decide(id, true, body == null ? null : body.get("comment"), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a key operation")
    @Permission(name = "Reject Key Operation", code = "REJECT_KEY_OPERATION")
    @PostMapping("/operations/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication authentication) {
        return apiResponseUtil.getResponse(keyService.decide(id, false, body == null ? null : body.get("comment"), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Re-wrap data keys", description = "After a new master key is put first in MF_MASTER_KEYS")
    @Permission(name = "Rewrap Data Keys", code = "REWRAP_DATA_KEYS")
    @PostMapping("/rewrap")
    public ResponseEntity<?> rewrap(Authentication authentication) {
        return apiResponseUtil.getResponse(Map.of("rewrapped", keyService.rewrap(ctx(authentication))), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
