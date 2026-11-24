package tz.com.microfinace.documentGeneration.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

/** @param language en or sw; default: the customer's preferred language */
public record IssueOfferRequest(@NotNull UUID applicationId, @Pattern(regexp = "en|sw") String language) {
}
