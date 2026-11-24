package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record MfaTokenRequest(@NotBlank String mfaToken) {
}
