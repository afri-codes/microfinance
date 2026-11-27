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
}
