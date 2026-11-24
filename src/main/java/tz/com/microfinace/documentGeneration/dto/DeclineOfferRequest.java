package tz.com.microfinace.documentGeneration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeclineOfferRequest(@NotBlank @Size(max = 500) String reason) {
}
