package tz.com.microfinace.documentGeneration.dto;

import tz.com.microfinace.documentGeneration.entities.OfferStatus;
import tz.com.microfinace.documentGeneration.entities.SignatureMethod;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record LoanOfferResponse(UUID id, String offerNo, UUID applicationId, String applicationNo, UUID customerId, OfferStatus status, String language,
                                LocalDate expiresOn, UUID offerFileId, String offerSha256, LocalDateTime otpSentAt, String otpPhoneMasked,
                                SignatureMethod signatureMethod, LocalDateTime signedAt, UUID signedWith, boolean acknowledged, UUID signedFileId,
                                String signedSha256, String declineReason, UUID issuedBy, LocalDateTime issuedAt, KeyFacts keyFacts) {
}
