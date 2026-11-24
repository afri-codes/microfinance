package tz.com.microfinace.privacy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** Cross-border transfer register (BP-51). */
public final class TransferDtos {
    private TransferDtos() {
    }

    public record TransferRequestDto(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9-]{1,59}") String recipientCode, @NotBlank @Size(max = 200) String recipientName,
                                     @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode, @NotBlank @Size(max = 500) String dataCategories,
                                     @NotBlank @Size(max = 500) String purpose, @Size(max = 100) String frequency, @Size(max = 300) String legalBasis) {
    }

    /** @param permitRef e.g. the PDPC permit number where one is required */
    public record ApproveDto(@Size(max = 100) String permitRef, @Size(max = 1000) String conditions, LocalDate expiresOn) {
    }

    public record CheckDto(@NotBlank String recipientCode, @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode) {
    }
}
