package tz.com.microfinace.keySecrets.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.keySecrets.entities.KeyOperation;

/** @param scope a tenant id, or PLATFORM */
public record KeyOperationRequest(@NotBlank String scope, @NotNull KeyOperation.Action action, @NotBlank @Size(max = 500) String reason) {
}
