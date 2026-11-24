package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The challenge token from the password step and the code: 6 digits from the app or SMS, or a recovery code (xxxxx-xxxxx). */
public record MfaVerifyRequest(@NotBlank String mfaToken, @NotBlank @Size(max = 20) String code) {
}
