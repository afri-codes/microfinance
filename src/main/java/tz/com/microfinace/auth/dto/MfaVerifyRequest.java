package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The challenge token from the password step and the code: 6 digits from the app or SMS, a recovery code (xxxxx-xxxxx),
 * or a passkey assertion as JSON (credentialId, clientDataJSON, authenticatorData, signature, userHandle; base64url).
 */
public record MfaVerifyRequest(@NotBlank String mfaToken, @NotBlank @Size(max = 8000) String code) {
}
