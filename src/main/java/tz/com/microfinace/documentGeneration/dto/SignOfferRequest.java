package tz.com.microfinace.documentGeneration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** @param acknowledged the customer confirms they understood the key facts (BP-64 step 5); must be true */
public record SignOfferRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code, boolean acknowledged) {
}
