package tz.com.microfinace.auth.services;

import tz.com.microfinace.auth.dto.*;

import java.util.UUID;

public interface AuthenticationService {

    LoginResponse authenticate(LoginRequest loginRequest);

    /** Rotates the refresh token and returns a new access token. */
    LoginResponse refresh(String refreshToken);

    /** Second sign-in step (FR-IAM-01): the code for the challenge returned by {@link #authenticate}; issues the tokens. */
    LoginResponse verifyMfa(String mfaToken, String code, String ip);

    /** Sends the sign-in code by SMS instead of (or again after) the first method. */
    LoginResponse sendMfaSms(String mfaToken);

    /** Ends the session the refresh token belongs to. */
    void logout(String refreshToken);

    /** Sends a reset link if the account exists; answers the same either way so emails cannot be probed. */
    void doForgetPassword(ForgotPasswordDto passwordRequest);

    void doResetPassword(PasswordChangeDto passwordChange);

    void doChangePassword(PasswordChangeDto passwordChange, UUID userId);

    /** Activation by link: sets the user's first password. */
    void verifyAndActivateUserAccount(TokenVerificationDto tokenVerificationDto);

    /** Activation by code: sets the user's first password. */
    void activateDeactivateUserAccount(UserCodeActivation userCodeActivation);

    void resendActivationCode(ResendCode resendCode);

    /** Issues the session of a customer whose phone, OTP and PIN were checked by the self-service channel (BP-42). */
    LoginResponse signInCustomer(UUID userId);
}
