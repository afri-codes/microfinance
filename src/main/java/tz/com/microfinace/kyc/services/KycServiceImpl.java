package tz.com.microfinace.kyc.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.OnboardingChannel;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.dto.*;
import tz.com.microfinace.kyc.entities.*;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;
import tz.com.microfinace.kyc.repositories.ScreeningResultRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class KycServiceImpl implements KycService {
    private static final String MANUAL = "MANUAL";

    private final KycProfileRepository profileRepository;
    private final ScreeningResultRepository screeningResults;
    private final CustomerService customerService;
    private final ScreeningService screeningService;
    private final FileService fileService;
    private final List<IdentityVerifier> identityVerifiers;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private KycDocumentChecks documentChecks;
    @org.springframework.beans.factory.annotation.Value("${customer.profile.min-completeness:70}")
    private int minCompleteness = 70;

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<KycTier> approvedTier(UUID tenantId, UUID customerId) {
        return profileRepository.findByTenantIdAndCustomerId(tenantId, customerId)
                .filter(p -> p.getStatus() == KycStatus.APPROVED || p.getStatus() == KycStatus.REVIEW_DUE)
                .map(KycProfile::getTier);
    }

    @Override
    @Transactional
    public int importApproved(UUID tenantId, UUID customerId, KycTier tier, RiskLevel risk, boolean pep, LocalDate nextReviewDate, UUID actorId) {
        CustomerKycView customer = customerService.getForKyc(tenantId, customerId);
        KycProfile profile = profileRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElseGet(() -> newProfile(customer));
        if (profile.getStatus() != KycStatus.NOT_STARTED) {
            throw new AfriException(customer.customerNo() + " already has KYC " + profile.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDateTime now = LocalDateTime.now();
        profile.setStatus(KycStatus.APPROVED);
        profile.setTier(tier);
        profile.setRiskLevel(risk);
        profile.setPep(pep);
        profile.setSubmittedBy(actorId);
        profile.setSubmittedAt(now);
        profile.setFirstApprovedBy(actorId);
        profile.setFirstApprovedAt(now);
        profile.setApprovedBy(actorId);
        profile.setApprovedAt(now);
        profile.setDecisionReason("Migrated: KYC completed by the institution before cut-over");
        profile.setNextReviewDate(nextReviewDate);
        profile.setCreatedBy(actorId);
        profileRepository.save(profile);
        customerService.updateKycStatus(tenantId, customerId, KycStatus.APPROVED.name());
        return screeningService.screen(customer).size();
    }

    @Override
    @Transactional(readOnly = true)
    public KycProfileResponse getProfile(UUID customerId, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = profileRepository.findByTenantIdAndCustomerId(customer.tenantId(), customerId)
                .orElseGet(() -> newProfile(customer));
        return response(profile, customer);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<KycProfileResponse> getProfiles(KycStatus status, Pageable pageable, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Page<KycProfile> page = status == null ? profileRepository.findByTenantId(tenantId, pageable)
                : profileRepository.findByTenantIdAndStatus(tenantId, status, pageable);
        return page.map(p -> response(p, customerService.getForKyc(tenantId, p.getCustomerId())));
    }

    @Override
    @Transactional
    public KycProfileResponse addDocument(UUID customerId, KycDocumentRequest request, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = editableProfile(customer);
        // The file must be one of this institution's uploads (DocumentManagement is tenant-scoped)
        if (fileService.getFileById(request.getFileId().toString(), ctx) == null) {
            throw new AfriException("File not found; upload it first through /api/file-upload/uploads", ResponseEnum.NOT_FOUND);
        }
        if (request.getExpiryDate() != null && !request.getExpiryDate().isAfter(LocalDate.now())) {
            throw new AfriException("This document has expired", ResponseEnum.VALIDATION_ERROR);
        }
        KycDocument document = new KycDocument(profile, request.getDocType(), request.getFileId(),
                blankToNull(request.getDocumentNumber()), request.getIssueDate(), request.getExpiryDate(), DocumentStatus.PENDING, null);
        document.setCreatedBy(ctx.userId());
        profile.getDocuments().add(document);
        profileRepository.save(profile);
        return response(profile, customer);
    }

    @Override
    @Transactional
    public KycProfileResponse removeDocument(UUID customerId, UUID documentId, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = editableProfile(customer);
        KycDocument document = profile.getDocuments().stream().filter(d -> d.getId().equals(documentId)).findFirst()
                .orElseThrow(() -> new AfriException("Document not found", ResponseEnum.NOT_FOUND));
        if (document.getStatus() == DocumentStatus.ACCEPTED) {
            throw new AfriException("An accepted document stays on record; add a newer one instead", ResponseEnum.VALIDATION_ERROR);
        }
        profile.getDocuments().remove(document);
        profileRepository.save(profile);
        return response(profile, customer);
    }

    @Override
    @Transactional
    public KycProfileResponse submit(UUID customerId, KycSubmitRequest request, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        if (customer.status() == CustomerStatus.CLOSED || customer.status() == CustomerStatus.DECEASED) {
            throw new AfriException("KYC cannot be submitted for a " + customer.status() + " customer", ResponseEnum.VALIDATION_ERROR);
        }
        // BP-07 business rule: the profile must be complete enough before KYC is asked for
        var completeness = customerService.completeness(customer.tenantId(), customerId);
        if (completeness != null && completeness.percent() < minCompleteness) {
            throw new AfriException("The profile is " + completeness.percent() + "% complete; at least " + minCompleteness
                    + "% is needed before KYC. Missing: " + String.join(", ", completeness.missing()), ResponseEnum.VALIDATION_ERROR);
        }
        KycProfile profile = editableProfile(customer);
        profile.setTier(request.getTier());
        profile.setSourceOfFunds(blankToNull(request.getSourceOfFunds()));
        requireDocuments(profile, customer);

        verifyIdentity(profile, customer, ctx);
        if (documentChecks != null) { // OCR, face match and liveness (BP-08 steps 1 and 3); unavailable ones are done by eye
            documentChecks.run(profile, customer, ctx).forEach(c -> addCheck(profile, c.type(), c.provider(), c.result(), c.score(), c.note(), ctx.userId()));
        }
        List<ScreeningResult> hits = screeningService.screen(customer);
        profile.setRiskLevel(assessRisk(customer, hits, profile.isPep()));
        if (!KycRules.tierIsEnough(profile.getTier(), profile.getRiskLevel(), profile.isPep())) {
            throw new AfriException("This customer is high risk: submit at the ENHANCED tier with source of funds", ResponseEnum.VALIDATION_ERROR);
        }
        profile.setStatus(KycStatus.SUBMITTED);
        profile.setSubmittedBy(ctx.userId());
        profile.setSubmittedAt(LocalDateTime.now());
        profile.setFirstApprovedBy(null);
        profile.setFirstApprovedAt(null);
        profile.setDecisionReason(null);
        profileRepository.save(profile);
        customerService.updateKycStatus(customer.tenantId(), customerId, KycStatus.SUBMITTED.name());
        log.info("KYC of {} submitted at {} by {} (risk {})", customer.customerNo(), profile.getTier(), ctx.userId(), profile.getRiskLevel());
        return response(profile, customer);
    }

    @Override
    @Transactional
    public KycProfileResponse recordCheck(UUID customerId, ManualCheckRequest request, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = existingProfile(customer);
        if (request.getResult() == CheckResult.UNAVAILABLE) {
            throw new AfriException("Record PASSED or FAILED", ResponseEnum.VALIDATION_ERROR);
        }
        // Like an approval, a manual verification cannot come from the person who onboarded or submitted the customer
        requireIndependent(ctx.userId(), customer, profile, "verify");
        addCheck(profile, request.getCheckType(), MANUAL, request.getResult(), null, request.getNote(), ctx.userId());
        profileRepository.save(profile);
        return response(profile, customer);
    }

    @Override
    @Transactional
    public KycProfileResponse approve(UUID customerId, String comment, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = existingProfile(customer);
        if (profile.getStatus() != KycStatus.SUBMITTED) {
            throw new AfriException("Only a SUBMITTED KYC can be approved; this one is " + profile.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        requireIndependent(ctx.userId(), customer, profile, "approve");
        requireReadyForApproval(profile, customer);
        LocalDateTime now = LocalDateTime.now();
        if (profile.isPep() || profile.getRiskLevel() == RiskLevel.HIGH) {
            profile.setFirstApprovedBy(ctx.userId());
            profile.setFirstApprovedAt(now);
            profile.setStatus(KycStatus.UNDER_REVIEW);
            profile.setDecisionReason(comment);
            profileRepository.save(profile);
            log.info("KYC of {} first-approved by {}; enhanced due diligence approval needed", customer.customerNo(), ctx.userId());
            return response(profile, customer);
        }
        return complete(profile, customer, comment, ctx);
    }

    @Override
    @Transactional
    public KycProfileResponse approveEnhanced(UUID customerId, String comment, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = existingProfile(customer);
        if (profile.getStatus() != KycStatus.UNDER_REVIEW) {
            throw new AfriException("Enhanced due diligence approval follows a first approval; this KYC is " + profile.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        requireIndependent(ctx.userId(), customer, profile, "approve");
        if (Objects.equals(ctx.userId(), profile.getFirstApprovedBy())) {
            throw new AfriException("The second approval must come from a different person", ResponseEnum.FORBIDDEN);
        }
        requireReadyForApproval(profile, customer);
        return complete(profile, customer, comment, ctx);
    }

    @Override
    @Transactional
    public KycProfileResponse reject(UUID customerId, String reason, AuthContext ctx) {
        return decideNegative(customerId, reason, KycStatus.REJECTED, ctx);
    }

    @Override
    @Transactional
    public KycProfileResponse returnForCorrection(UUID customerId, String reason, AuthContext ctx) {
        return decideNegative(customerId, reason, KycStatus.RETURNED, ctx);
    }

    @Override
    @Transactional
    public KycProfileResponse rescreen(UUID customerId, AuthContext ctx) {
        CustomerKycView customer = customer(customerId, ctx);
        screeningService.screen(customer);
        return getProfile(customerId, ctx);
    }

    // ---- approval ----

    private KycProfileResponse complete(KycProfile profile, CustomerKycView customer, String comment, AuthContext ctx) {
        LocalDateTime now = LocalDateTime.now();
        profile.getDocuments().stream().filter(d -> d.getStatus() == DocumentStatus.PENDING).forEach(d -> d.setStatus(DocumentStatus.ACCEPTED));
        profile.setStatus(KycStatus.APPROVED);
        profile.setApprovedBy(ctx.userId());
        profile.setApprovedAt(now);
        profile.setDecisionReason(comment);
        // The next review comes with the tier's cycle, or earlier if an accepted document expires before then (BP-09)
        LocalDate review = now.toLocalDate().plus(KycRules.reviewCycle(profile.getTier()));
        for (KycDocument d : profile.getDocuments()) {
            if (d.getStatus() == DocumentStatus.ACCEPTED && d.getExpiryDate() != null && d.getExpiryDate().isBefore(review)) {
                review = d.getExpiryDate();
            }
        }
        profile.setNextReviewDate(review);
        profileRepository.save(profile);
        if (customer.status() == CustomerStatus.PENDING_KYC) {
            customerService.activateAfterKyc(customer.tenantId(), customer.id(), ctx.userId());
        } else {
            customerService.updateKycStatus(customer.tenantId(), customer.id(), KycStatus.APPROVED.name());
        }
        log.info("KYC of {} approved by {}; next review {}", customer.customerNo(), ctx.userId(), review);
        return response(profile, customer);
    }

    private void requireReadyForApproval(KycProfile profile, CustomerKycView customer) {
        List<ScreeningResult> hits = screeningService.screen(customer);
        if (hits.stream().anyMatch(h -> h.getStatus() == ScreeningStatus.POTENTIAL)) {
            throw new AfriException("Open screening alerts must be resolved by compliance first", ResponseEnum.VALIDATION_ERROR);
        }
        if (hits.stream().anyMatch(h -> h.getStatus() == ScreeningStatus.TRUE_MATCH && h.getCategory() != ListCategory.PEP)) {
            throw new AfriException("Confirmed sanctions or blacklist match: the KYC cannot be approved", ResponseEnum.FORBIDDEN);
        }
        if (!KycRules.tierIsEnough(profile.getTier(), profile.getRiskLevel(), profile.isPep())) {
            throw new AfriException("This customer is high risk or a PEP: return the KYC to collect ENHANCED documents", ResponseEnum.VALIDATION_ERROR);
        }
        requireDocuments(profile, customer);
        if (customer.type() == CustomerType.INDIVIDUAL && !nationalIdPassed(profile)) {
            throw new AfriException("The national ID is not verified: record a NATIONAL_ID check", ResponseEnum.VALIDATION_ERROR);
        }
        if (customer.type() == CustomerType.JOINT) {
            for (UUID holderId : customer.jointHolderIds()) {
                KycStatus holder = profileRepository.findByTenantIdAndCustomerId(customer.tenantId(), holderId)
                        .map(KycProfile::getStatus).orElse(KycStatus.NOT_STARTED);
                if (holder != KycStatus.APPROVED && holder != KycStatus.REVIEW_DUE) {
                    throw new AfriException("Every joint holder needs approved KYC first", ResponseEnum.VALIDATION_ERROR);
                }
            }
        }
    }

    /** FR-CUS-09: the person who onboarded the customer or submitted the KYC cannot also clear it. */
    private static void requireIndependent(UUID userId, CustomerKycView customer, KycProfile profile, String action) {
        if (userId == null) {
            throw new AfriException("Approver could not be identified", ResponseEnum.AUTH_ERROR);
        }
        if (Objects.equals(userId, customer.createdBy())) {
            throw new AfriException("You onboarded this customer, so you cannot " + action + " their KYC", ResponseEnum.FORBIDDEN);
        }
        if (Objects.equals(userId, profile.getSubmittedBy())) {
            throw new AfriException("You submitted this KYC, so you cannot " + action + " it", ResponseEnum.FORBIDDEN);
        }
    }

    private KycProfileResponse decideNegative(UUID customerId, String reason, KycStatus outcome, AuthContext ctx) {
        if (reason == null || reason.isBlank()) {
            throw new AfriException("A reason must be given", ResponseEnum.VALIDATION_ERROR);
        }
        CustomerKycView customer = customer(customerId, ctx);
        KycProfile profile = existingProfile(customer);
        if (profile.getStatus() != KycStatus.SUBMITTED && profile.getStatus() != KycStatus.UNDER_REVIEW) {
            throw new AfriException("Only a KYC under review can be " + outcome.name().toLowerCase(Locale.ROOT) + "; this one is "
                    + profile.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        profile.setStatus(outcome);
        profile.setDecisionReason(reason);
        profile.setFirstApprovedBy(null);
        profile.setFirstApprovedAt(null);
        profileRepository.save(profile);
        customerService.updateKycStatus(customer.tenantId(), customerId, outcome.name());
        log.info("KYC of {} {} by {}: {}", customer.customerNo(), outcome, ctx.userId(), reason);
        return response(profile, customer);
    }

    // ---- checks, risk and documents ----

    /** National ID verification through a provider when one supports the customer; otherwise flagged for a manual check. */
    private void verifyIdentity(KycProfile profile, CustomerKycView customer, AuthContext ctx) {
        if (customer.type() != CustomerType.INDIVIDUAL || nationalIdPassed(profile)) {
            return;
        }
        Optional<IdentityVerifier> verifier = identityVerifiers.stream().filter(v -> v.supports(customer)).findFirst();
        if (verifier.isEmpty()) {
            addCheck(profile, CheckType.NATIONAL_ID, "NONE", CheckResult.UNAVAILABLE, null,
                    "No national ID service configured: verify manually", ctx.userId());
            return;
        }
        IdentityVerifier.Outcome outcome;
        try {
            outcome = verifier.get().verify(customer);
        } catch (RuntimeException e) {
            log.warn("National ID verification with {} failed: {}", verifier.get().providerName(), e.getMessage());
            outcome = new IdentityVerifier.Outcome(CheckResult.UNAVAILABLE, null, "Service unavailable: verify manually and re-verify later");
        }
        addCheck(profile, CheckType.NATIONAL_ID, verifier.get().providerName(), outcome.result(), outcome.score(), outcome.note(), ctx.userId());
    }

    /** BP-08 step 5, before rules-service exists: confirmed PEP = HIGH; business, joint or self-service = MEDIUM. */
    static RiskLevel assessRisk(CustomerKycView customer, List<ScreeningResult> hits, boolean pep) {
        boolean confirmedPep = pep || hits.stream().anyMatch(h -> h.getStatus() == ScreeningStatus.TRUE_MATCH && h.getCategory() == ListCategory.PEP);
        if (confirmedPep) return RiskLevel.HIGH;
        if (customer.type() != CustomerType.INDIVIDUAL || customer.createdChannel() == OnboardingChannel.SELF_SERVICE) return RiskLevel.MEDIUM;
        return RiskLevel.LOW;
    }

    private void requireDocuments(KycProfile profile, CustomerKycView customer) {
        List<DocumentType> missing = missingDocuments(profile, customer);
        if (!missing.isEmpty()) {
            throw new AfriException("Missing documents for " + profile.getTier() + " KYC: " + missing, ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        if (profile.getDocuments().stream().anyMatch(d -> d.getStatus() != DocumentStatus.REJECTED
                && d.getExpiryDate() != null && !d.getExpiryDate().isAfter(today))) {
            throw new AfriException("Some documents have expired; remove them and add current ones", ResponseEnum.VALIDATION_ERROR);
        }
        if (profile.getTier() == KycTier.ENHANCED && profile.getSourceOfFunds() == null) {
            throw new AfriException("ENHANCED KYC needs the customer's source of funds", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static List<DocumentType> missingDocuments(KycProfile profile, CustomerKycView customer) {
        Set<DocumentType> have = new HashSet<>();
        profile.getDocuments().stream().filter(d -> d.getStatus() != DocumentStatus.REJECTED).forEach(d -> have.add(d.getDocType()));
        KycTier tier = profile.getTier() == null ? KycTier.STANDARD : profile.getTier();
        return KycRules.requiredDocuments(tier, customer.type()).stream().filter(t -> !have.contains(t)).toList();
    }

    private static boolean nationalIdPassed(KycProfile profile) {
        // The latest NATIONAL_ID check counts: a later FAILED overrides an earlier PASSED
        return profile.getChecks().stream().filter(c -> c.getCheckType() == CheckType.NATIONAL_ID)
                .reduce((first, second) -> second).map(c -> c.getResult() == CheckResult.PASSED).orElse(false);
    }

    private static void addCheck(KycProfile profile, CheckType type, String provider, CheckResult result, BigDecimal score,
                                 String note, UUID actorId) {
        KycCheck check = new KycCheck(profile, type, provider, result, score, note, LocalDateTime.now());
        check.setCreatedBy(actorId);
        profile.getChecks().add(check);
    }

    // ---- loading ----

    private CustomerKycView customer(UUID customerId, AuthContext ctx) {
        return customerService.getForKyc(requireTenant(ctx), customerId);
    }

    private KycProfile editableProfile(CustomerKycView customer) {
        KycProfile profile = profileRepository.findByTenantIdAndCustomerId(customer.tenantId(), customer.id())
                .orElseGet(() -> profileRepository.save(newProfile(customer)));
        if (!profile.isEditable()) {
            throw new AfriException("The KYC is " + profile.getStatus() + " and cannot be changed now", ResponseEnum.VALIDATION_ERROR);
        }
        return profile;
    }

    private KycProfile existingProfile(CustomerKycView customer) {
        return profileRepository.findByTenantIdAndCustomerId(customer.tenantId(), customer.id())
                .orElseThrow(() -> new AfriException("KYC has not been started for this customer", ResponseEnum.NOT_FOUND));
    }

    private static KycProfile newProfile(CustomerKycView customer) {
        KycProfile profile = new KycProfile();
        profile.setTenantId(customer.tenantId());
        profile.setCustomerId(customer.id());
        profile.setStatus(KycStatus.NOT_STARTED);
        return profile;
    }

    private KycProfileResponse response(KycProfile p, CustomerKycView customer) {
        List<ScreeningResultResponse> hits = screeningResults.findByCustomerId(customer.id()).stream()
                .map(ScreeningResultResponse::from).toList();
        return new KycProfileResponse(customer.id(), customer.customerNo(), customer.displayName(), p.getStatus(), p.getTier(),
                p.getRiskLevel(), p.isPep(), p.getSourceOfFunds(), p.getSubmittedBy(), p.getSubmittedAt(), p.getFirstApprovedBy(),
                p.getFirstApprovedAt(), p.getApprovedBy(), p.getApprovedAt(), p.getDecisionReason(), p.getNextReviewDate(),
                p.getDocuments().stream().map(KycDocumentResponse::from).toList(),
                p.getChecks().stream().map(KycCheckResponse::from).toList(),
                hits, missingDocuments(p, customer));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("KYC belongs to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
