package tz.com.microfinace.auth.controllers;


import afriSecurity.annotations.Permission;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.dto.*;
import tz.com.microfinace.auth.services.AuthInitializer;
import tz.com.microfinace.auth.services.AuthenticationService;


/**
 * Controller for handling user authentication and account management.
 */
@Tag(name = "Authentication Controller", description = "Handles login (token issuing), password management")

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {
    private final AuthenticationService authenticationService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthInitializer authInitializer;
    private final tz.com.microfinace.auth.services.MfaService mfaService;

    @Operation(summary = "Handles user login", description = "This endpoint allows users to log in by providing their credentials.")
    @Permission(name = "User Login", code = "USER_LOGIN")
    @PostMapping("/authenticate")
    public ResponseEntity<?> authenticate(@RequestBody @Valid LoginRequest loginRequest, HttpServletRequest request) {
        loginRequest.setIp(request.getRemoteAddr()); // never trust an IP sent in the body
        log.info("Going to authenticate {}", loginRequest);
        return apiResponseUtil.getResponse(authenticationService.authenticate(loginRequest));
    }

    @Operation(summary = "Second sign-in step", description = "Staff: the code from the authenticator app, the SMS code, or a recovery "
            + "code, for the mfaToken returned by /authenticate. Issues the tokens; on enrolment also returns recovery codes, once")
    @Permission(name = "Verify Sign-in Code", code = "VERIFY_MFA_CODE")
    @PostMapping("/mfa/verify")
    public ResponseEntity<?> verifyMfa(@RequestBody @Valid MfaVerifyRequest body, HttpServletRequest request) {
        return apiResponseUtil.getResponse(authenticationService.verifyMfa(body.mfaToken(), body.code(), request.getRemoteAddr()));
    }

    @Operation(summary = "Passkey options for the second step", description = "WebAuthn request options (challenge, allowed credentials) for this mfaToken; "
            + "send the assertion as the code to /mfa/verify")
    @Permission(name = "Sign-in Passkey Options", code = "MFA_PASSKEY_OPTIONS")
    @PostMapping("/mfa/passkey-options")
    public ResponseEntity<?> passkeyOptions(@RequestBody @Valid MfaTokenRequest body) {
        return apiResponseUtil.getResponse(mfaService.passkeyOptions(body.mfaToken()), afriUtils.enums.ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Sign-in code by SMS", description = "Sends the code by SMS to the user's mobile number (resend after a minute, 3 at most)")
    @Permission(name = "Send Sign-in Code by SMS", code = "SEND_MFA_SMS")
    @PostMapping("/mfa/sms")
    public ResponseEntity<?> sendMfaSms(@RequestBody @Valid MfaTokenRequest body) {
        return apiResponseUtil.getResponse(authenticationService.sendMfaSms(body.mfaToken()));
    }

    @Operation(summary = "Refresh session", description = "Exchange a refresh token for a new access token and a new refresh token "
            + "(the old one stops working). 401 means the session is over and the user must sign in again")
    @Permission(name = "Refresh Token", code = "REFRESH_TOKEN")
    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody @Valid RefreshTokenRequest request) {
        return apiResponseUtil.getResponse(authenticationService.refresh(request.getRefreshToken()));
    }

    @Operation(summary = "Logout", description = "Revoke the session the refresh token belongs to. The access token simply expires")
    @Permission(name = "Logout", code = "LOGOUT")
    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestBody @Valid RefreshTokenRequest request) {
        authenticationService.logout(request.getRefreshToken());
        return apiResponseUtil.getResponse(null, null, "Signed out", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a password reset link", description = "Always answers the same, whether or not the email exists")
    @Permission(name = "Forgot Password", code = "FORGOT_PASSWORD")
    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody @Valid ForgotPasswordDto passwordRequest) {
        authenticationService.doForgetPassword(passwordRequest);
        return apiResponseUtil.getResponse(null, null, "If the account exists, a password reset link has been sent", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reset password with the emailed link", description = "Signs the account out everywhere")
    @Permission(name = "Reset Password", code = "RESET_PASSWORD")
    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody PasswordChangeDto passwordChange) {
        authenticationService.doResetPassword(passwordChange);
        return apiResponseUtil.getResponse(null, null, "Password changed successful", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Re-sync permissions", description = "Copies @Permission codes into the permissions table and refreshes built-in roles")
    @Permission(name = "Load Permissions", code = "LOAD_PERMISSIONS")
    @GetMapping("/load-permissions")
    public ResponseEntity<?> loadPermissions() {
        authInitializer.syncPermissions();
        authInitializer.refreshSystemRoles();
        return apiResponseUtil.getResponse(ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Activate account with the emailed link", description = "Sets the user's first password")
    @Permission(name = "Verify User Account", code = "VERIFY_USER_ACCOUNT")
    @PostMapping("/verifications")
    public ResponseEntity<?> verifyUserAccount(@RequestBody @Valid TokenVerificationDto tokenVerificationDto) {
        authenticationService.verifyAndActivateUserAccount(tokenVerificationDto);
        return apiResponseUtil.getResponse(null, "User account verified successful", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Activate account with the SMS/email code", description = "Sets the user's first password")
    @Permission(name = "Activate User Account", code = "ACTIVATE_USER_ACCOUNT")
    @PutMapping("/account-activation")
    public ResponseEntity<?> activateUser(@RequestBody @Valid UserCodeActivation userCodeActivation) {
        authenticationService.activateDeactivateUserAccount(userCodeActivation);
        return apiResponseUtil.getResponse(null, null, "Account activated successful", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "resend activation code", description = "Resend activation code to user's email")
    @Permission(name = "Resend Activation Code", code = "RESEND_ACTIVATION_CODE")
    @PostMapping("/resend-activation")
    public ResponseEntity<?> resendActivationCode(@RequestBody @Valid ResendCode resendCode) {
        authenticationService.resendActivationCode(resendCode);
        return apiResponseUtil.getResponse(null, null, ResponseEnum.SUCCESS);
    }


}
