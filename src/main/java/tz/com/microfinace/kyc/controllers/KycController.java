package tz.com.microfinace.kyc.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.kyc.dto.*;
import tz.com.microfinace.kyc.entities.KycStatus;
import tz.com.microfinace.kyc.services.KycService;

import java.util.UUID;

/** KYC of the caller's institution's customers (BP-08). The customer's creator and the submitter can never approve. */
@Tag(name = "KYC Controller", description = "KYC documents, checks, submission, review and approval")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kyc")
public class KycController {
    private final KycService kycService;
    private final tz.com.microfinace.kyc.services.KycLimits kycLimits;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "KYC review queue", description = "Filter by status, e.g. SUBMITTED or UNDER_REVIEW (waiting for EDD approval)")
    @Permission(name = "View KYC Queue", code = "VIEW_KYC_QUEUE")
    @GetMapping
    public ResponseEntity<?> getProfiles(@RequestParam(required = false) KycStatus status,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("submittedAt").ascending());
        return apiResponseUtil.getResponse(kycService.getProfiles(status, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A customer's KYC", description = "Documents, checks, screening hits and the documents still missing")
    @Permission(name = "View KYC", code = "VIEW_KYC")
    @GetMapping("/{customerId}")
    public ResponseEntity<?> getProfile(@PathVariable UUID customerId, Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.getProfile(customerId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Attach a document", description = "Upload the file first through /api/file-upload/uploads, then attach its id")
    @Permission(name = "Upload KYC Document", code = "KYC_DOCUMENT_UPLOAD")
    @PostMapping("/{customerId}/documents")
    public ResponseEntity<?> addDocument(@PathVariable UUID customerId, @RequestBody @Valid KycDocumentRequest request,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.addDocument(customerId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Remove a document that is not yet accepted")
    @Permission(name = "Remove KYC Document", code = "KYC_DOCUMENT_REMOVE")
    @DeleteMapping("/{customerId}/documents/{documentId}")
    public ResponseEntity<?> removeDocument(@PathVariable UUID customerId, @PathVariable UUID documentId, Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.removeDocument(customerId, documentId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Submit KYC for review", description = "Runs ID verification and screening and assesses risk; "
            + "high-risk customers must be submitted at the ENHANCED tier")
    @Permission(name = "Submit KYC", code = "KYC_SUBMIT")
    @PostMapping("/{customerId}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID customerId, @RequestBody @Valid KycSubmitRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.submit(customerId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record a manual check", description = "e.g. national ID verified by hand while the ID service is unavailable")
    @Permission(name = "Record KYC Check", code = "KYC_CHECK_RECORD")
    @PostMapping("/{customerId}/checks")
    public ResponseEntity<?> recordCheck(@PathVariable UUID customerId, @RequestBody @Valid ManualCheckRequest request,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.recordCheck(customerId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve KYC (checker)", description = "Activates the customer; high-risk and PEP customers then need an EDD approval")
    @Permission(name = "Approve KYC", code = "KYC_APPROVE")
    @PostMapping("/{customerId}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID customerId, @RequestBody(required = false) @Valid ReasonRequest request,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.approve(customerId, reason(request), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Enhanced due diligence approval (second checker)", description = "For high-risk and PEP customers, by a different person")
    @Permission(name = "Approve KYC Enhanced Due Diligence", code = "KYC_APPROVE_EDD")
    @PostMapping("/{customerId}/approve-edd")
    public ResponseEntity<?> approveEnhanced(@PathVariable UUID customerId, @RequestBody(required = false) @Valid ReasonRequest request,
                                             Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.approveEnhanced(customerId, reason(request), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject KYC", description = "Reason required")
    @Permission(name = "Reject KYC", code = "KYC_REJECT")
    @PostMapping("/{customerId}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID customerId, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.reject(customerId, reason(request), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Return KYC to the officer", description = "For more information or documents; reason required")
    @Permission(name = "Return KYC", code = "KYC_RETURN")
    @PostMapping("/{customerId}/return")
    public ResponseEntity<?> returnForCorrection(@PathVariable UUID customerId, @RequestBody @Valid ReasonRequest request,
                                                 Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.returnForCorrection(customerId, reason(request), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Screen the customer again")
    @Permission(name = "Rescreen Customer", code = "KYC_RESCREEN")
    @PostMapping("/{customerId}/rescreen")
    public ResponseEntity<?> rescreen(@PathVariable UUID customerId, Authentication authentication) {
        return apiResponseUtil.getResponse(kycService.rescreen(customerId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "KYC tier limits", description = "Balance cap, monthly deposits and daily withdrawals per tier and currency (BP-13)")
    @Permission(name = "View Kyc Tier Limits", code = "VIEW_KYC_TIER_LIMITS")
    @GetMapping("/tier-limits")
    public ResponseEntity<?> tierLimits(Authentication authentication) {
        return apiResponseUtil.getResponse(kycLimits.limits(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set a KYC tier's limits", description = "Empty = no limit; a deeper tier never allows less than a shallower one")
    @Permission(name = "Set Kyc Tier Limits", code = "SET_KYC_TIER_LIMITS")
    @PutMapping("/tier-limits")
    public ResponseEntity<?> setTierLimits(@RequestBody tz.com.microfinace.kyc.services.KycLimits.LimitRequest body, Authentication authentication) {
        return apiResponseUtil.getResponse(kycLimits.save(body, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }

    private static String reason(ReasonRequest request) {
        return request == null ? null : request.getReason();
    }
}
