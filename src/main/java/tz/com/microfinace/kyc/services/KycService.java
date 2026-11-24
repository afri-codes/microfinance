package tz.com.microfinace.kyc.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.kyc.dto.*;
import tz.com.microfinace.kyc.entities.KycStatus;

import java.util.UUID;

/** KYC verification of the caller's institution's customers (BP-08, BP-09). */
public interface KycService {

    /** The customer's KYC; NOT_STARTED with the STANDARD checklist when nothing has been done yet. */
    KycProfileResponse getProfile(UUID customerId, AuthContext ctx);

    Page<KycProfileResponse> getProfiles(KycStatus status, Pageable pageable, AuthContext ctx);

    KycProfileResponse addDocument(UUID customerId, KycDocumentRequest request, AuthContext ctx);

    KycProfileResponse removeDocument(UUID customerId, UUID documentId, AuthContext ctx);

    /** Runs ID verification and screening, assesses risk and puts the KYC in the review queue. */
    KycProfileResponse submit(UUID customerId, KycSubmitRequest request, AuthContext ctx);

    KycProfileResponse recordCheck(UUID customerId, ManualCheckRequest request, AuthContext ctx);

    /**
     * Checker step. Refused for the customer's creator and the submitter (FR-CUS-09). High-risk and PEP customers
     * go to UNDER_REVIEW and need {@link #approveEnhanced} by yet another person.
     */
    KycProfileResponse approve(UUID customerId, String comment, AuthContext ctx);

    /** Second approval for enhanced due diligence (BP-08 step 7). */
    KycProfileResponse approveEnhanced(UUID customerId, String comment, AuthContext ctx);

    KycProfileResponse reject(UUID customerId, String reason, AuthContext ctx);

    /** Back to the officer for more information or documents. */
    KycProfileResponse returnForCorrection(UUID customerId, String reason, AuthContext ctx);

    KycProfileResponse rescreen(UUID customerId, AuthContext ctx);

    /** For savings and loans: the tier of a customer's current KYC (approved, or approved and due for review), if any. */
    java.util.Optional<tz.com.microfinace.kyc.entities.KycTier> approvedTier(UUID tenantId, UUID customerId);

    /**
     * Data migration (E-19): records the KYC the institution completed before cut-over as APPROVED at that tier, then
     * screens the customer against the watchlists like any new customer (hits become alerts for compliance).
     * @return the number of screening hits
     */
    int importApproved(UUID tenantId, UUID customerId, tz.com.microfinace.kyc.entities.KycTier tier, tz.com.microfinace.kyc.entities.RiskLevel risk,
                       boolean pep, java.time.LocalDate nextReviewDate, UUID actorId);
}
