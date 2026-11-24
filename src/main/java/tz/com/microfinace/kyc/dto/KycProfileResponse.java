package tz.com.microfinace.kyc.dto;

import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.kyc.entities.KycStatus;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.RiskLevel;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The customer's KYC: documents, checks, screening hits and what is still missing (customer 360 KYC tab). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KycProfileResponse {
    private UUID customerId;
    private String customerNo;
    private String customerName;
    private KycStatus status;
    private KycTier tier;
    private RiskLevel riskLevel;
    private boolean pep;
    private String sourceOfFunds;
    private UUID submittedBy;
    private LocalDateTime submittedAt;
    private UUID firstApprovedBy;
    private LocalDateTime firstApprovedAt;
    private UUID approvedBy;
    private LocalDateTime approvedAt;
    private String decisionReason;
    private LocalDate nextReviewDate;
    private List<KycDocumentResponse> documents;
    private List<KycCheckResponse> checks;
    private List<ScreeningResultResponse> screeningHits;
    /** Documents still needed for the profile's tier (STANDARD when no tier is set yet). */
    private List<DocumentType> missingDocuments;
}
