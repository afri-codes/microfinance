package tz.com.microfinace.auth.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.StepUpService;
import tz.com.microfinace.auth.services.UserService;

import java.util.UUID;

/** Step-up re-authentication and per-user sign-in restrictions (BP-04). */
@Tag(name = "Security Controller", description = "Step-up re-authentication for sensitive actions; where and when a user may sign in")
@RestController
@RequestMapping("/api/security")
@RequiredArgsConstructor
public class SecurityController {
    private final StepUpService stepUpService;
    private final UserService userService;
    private final tz.com.microfinace.auth.services.Passkeys passkeys;
    private final tz.com.microfinace.auth.services.PrivilegedAccess privilegedAccess;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record AccessRestrictionsRequest(String allowedIps, String loginHours, String locale) {
    }

    @Operation(summary = "Step up", description = "Password or authenticator code again; returns a token for the X-Step-Up header, valid a few minutes")
    @Permission(name = "Step-up Re-authentication", code = "STEP_UP", exempted = true)
    @PostMapping("/step-up")
    public ResponseEntity<?> stepUp(@RequestBody StepUpService.StepUpRequest body, Authentication a) {
        return apiResponseUtil.getResponse(stepUpService.stepUp(body, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set a user's sign-in restrictions", description = "allowedIps: IPs or CIDR ranges, comma-separated; loginHours: HH:mm-HH:mm; blank removes")
    @Permission(name = "Set User Access Restrictions", code = "SET_USER_ACCESS_RESTRICTIONS")
    @PutMapping("/users/{id}/access-restrictions")
    public ResponseEntity<?> restrictions(@PathVariable UUID id, @RequestBody AccessRestrictionsRequest body, Authentication a) {
        return apiResponseUtil.getResponse(userService.setAccessRestrictions(id, body.allowedIps(), body.loginHours(), body.locale(),
                AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Ask for a role for a short window", description = "Just-in-time privileged access: reason, ticket, 5 to 480 minutes; another person approves")
    @Permission(name = "Request Privileged Access", code = "REQUEST_PRIVILEGED_ACCESS")
    @PostMapping("/privileged-access")
    public ResponseEntity<?> requestAccess(@RequestBody tz.com.microfinace.auth.services.PrivilegedAccess.GrantRequest body, Authentication a) {
        return apiResponseUtil.getResponse(privilegedAccess.request(body, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve or reject a privileged access request")
    @Permission(name = "Decide Privileged Access", code = "DECIDE_PRIVILEGED_ACCESS")
    @PostMapping("/privileged-access/{id}/decision")
    public ResponseEntity<?> decideAccess(@PathVariable UUID id, @RequestParam boolean approve, Authentication a) {
        return apiResponseUtil.getResponse(privilegedAccess.decide(id, approve, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Break glass", description = "Emergency access for one hour without approval; the security officer is alerted and must review it")
    @Permission(name = "Break Glass Access", code = "BREAK_GLASS_ACCESS")
    @tz.com.microfinace.auth.services.RequiresStepUp
    @PostMapping("/privileged-access/break-glass")
    public ResponseEntity<?> breakGlass(@RequestBody tz.com.microfinace.auth.services.PrivilegedAccess.GrantRequest body, Authentication a) {
        return apiResponseUtil.getResponse(privilegedAccess.breakGlass(body, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "End a privileged access grant now")
    @Permission(name = "Revoke Privileged Access", code = "REVOKE_PRIVILEGED_ACCESS")
    @PostMapping("/privileged-access/{id}/revoke")
    public ResponseEntity<?> revokeAccess(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(privilegedAccess.revoke(id, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Review a break-glass grant", description = "After checking what was done in the audit trail")
    @Permission(name = "Review Break Glass", code = "REVIEW_BREAK_GLASS")
    @PostMapping("/privileged-access/{id}/review")
    public ResponseEntity<?> reviewAccess(@PathVariable UUID id, @RequestBody java.util.Map<String, String> body, Authentication a) {
        return apiResponseUtil.getResponse(privilegedAccess.review(id, body.get("note"), AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Privileged access requested and active, and break-glass grants not yet reviewed")
    @Permission(name = "View Privileged Access", code = "VIEW_PRIVILEGED_ACCESS")
    @GetMapping("/privileged-access")
    public ResponseEntity<?> privilegedAccessList(Authentication a) {
        AuthContext ctx = AuthContext.of(a, authDetailsExtractor);
        return apiResponseUtil.getResponse(java.util.Map.of("open", privilegedAccess.open(ctx), "breakGlassToReview", privilegedAccess.unreviewedBreakGlass(ctx)),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Start registering a passkey", description = "WebAuthn creation options for navigator.credentials.create()")
    @Permission(name = "Register Passkey", code = "REGISTER_PASSKEY", exempted = true)
    @PostMapping("/passkeys/options")
    public ResponseEntity<?> passkeyRegistrationOptions(Authentication a) {
        return apiResponseUtil.getResponse(passkeys.registrationOptions(AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Finish registering a passkey", description = "clientDataJSON and attestationObject (base64url) from the browser")
    @Permission(name = "Save Passkey", code = "SAVE_PASSKEY", exempted = true)
    @PostMapping("/passkeys")
    public ResponseEntity<?> registerPasskey(@RequestBody tz.com.microfinace.auth.services.Passkeys.Registration body, Authentication a) {
        return apiResponseUtil.getResponse(passkeys.register(body, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "My passkeys")
    @Permission(name = "View My Passkeys", code = "VIEW_MY_PASSKEYS", exempted = true)
    @GetMapping("/passkeys")
    public ResponseEntity<?> myPasskeys(Authentication a) {
        return apiResponseUtil.getResponse(passkeys.mine(AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Remove one of my passkeys")
    @Permission(name = "Remove Passkey", code = "REMOVE_PASSKEY", exempted = true)
    @DeleteMapping("/passkeys/{id}")
    public ResponseEntity<?> removePasskey(@PathVariable UUID id, Authentication a) {
        passkeys.remove(id, AuthContext.of(a, authDetailsExtractor));
        return apiResponseUtil.getResponse(java.util.Map.of("removed", id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Passkey options for step-up", description = "Send the assertion JSON as the code of /step-up")
    @Permission(name = "Step-up Passkey Options", code = "STEP_UP_PASSKEY_OPTIONS", exempted = true)
    @PostMapping("/step-up/passkey-options")
    public ResponseEntity<?> stepUpPasskeyOptions(Authentication a) {
        AuthContext ctx = AuthContext.of(a, authDetailsExtractor);
        return apiResponseUtil.getResponse(passkeys.assertionOptions(ctx.userId(), tz.com.microfinace.auth.services.Passkeys.STEP_UP), ResponseEnum.SUCCESS);
    }
}
