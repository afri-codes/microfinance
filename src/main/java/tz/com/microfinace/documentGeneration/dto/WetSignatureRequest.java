package tz.com.microfinace.documentGeneration.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** @param fileId the scanned, signed offer uploaded to the document vault (type LOAN_AGREEMENT) */
public record WetSignatureRequest(@NotNull UUID fileId, boolean acknowledged) {
}
