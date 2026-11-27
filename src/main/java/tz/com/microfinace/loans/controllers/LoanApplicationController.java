package tz.com.microfinace.loans.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.services.*;

import java.time.LocalDate;
import java.util.UUID;

/** Loan origination to disbursement (BP-17 to BP-22). */
@Tag(name = "Loan Application Controller", description = "Applications, recommendation, approval and committee votes, offer acceptance and disbursement")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loan-applications")
public class LoanApplicationController {
    private final LoanApplicationService applicationService;
    private final tz.com.microfinace.loans.services.FieldVerificationService fieldVerification;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Search applications")
    @Permission(name = "Search Loan Applications", code = "SEARCH_LOAN_APPLICATIONS")
    @GetMapping
    public ResponseEntity<?> search(@RequestParam(required = false) ApplicationStatus status,
                                    @RequestParam(required = false) UUID customerId,
                                    @RequestParam(required = false) UUID branchId,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size,
                                    Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.search(status, customerId, branchId, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Application", description = "Drafts show the pre-checks they do not pass yet")
    @Permission(name = "View Loan Application", code = "VIEW_LOAN_APPLICATION")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.get(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Draft an application", description = "Schedule figures and pre-checks are calculated on every save")
    @Permission(name = "Create Loan Application", code = "CREATE_LOAN_APPLICATION")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody @Valid ApplicationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.create(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a draft")
    @Permission(name = "Update Loan Application", code = "UPDATE_LOAN_APPLICATION")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody @Valid ApplicationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.update(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Submit", description = "Refused while any pre-check fails")
    @Permission(name = "Submit Loan Application", code = "SUBMIT_LOAN_APPLICATION")
    @PostMapping("/{id}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.submit(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Recommend", description = "Credit analyst; never the loan officer")
    @Permission(name = "Recommend Loan Application", code = "RECOMMEND_LOAN_APPLICATION")
    @PostMapping("/{id}/recommendation")
    public ResponseEntity<?> recommend(@PathVariable UUID id, @RequestBody @Valid RecommendationRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.recommend(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve or vote to approve", description = "Above the single-approver limit, committee members vote until the quorum approves")
    @Permission(name = "Approve Loan Application", code = "APPROVE_LOAN_APPLICATION")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.approve(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject or vote to reject")
    @Permission(name = "Reject Loan Application", code = "REJECT_LOAN_APPLICATION")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.reject(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Return for changes", description = "Back to the loan officer as a draft")
    @Permission(name = "Return Loan Application", code = "RETURN_LOAN_APPLICATION")
    @PostMapping("/{id}/return")
    public ResponseEntity<?> returnForChanges(@PathVariable UUID id, @RequestBody @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.returnForChanges(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Record the customer's acceptance of the offer", description = "Before the offer expires")
    @Permission(name = "Accept Loan Offer", code = "ACCEPT_LOAN_OFFER")
    @PostMapping("/{id}/accept")
    public ResponseEntity<?> accept(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.accept(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Cancel")
    @Permission(name = "Cancel Loan Application", code = "CANCEL_LOAN_APPLICATION")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.cancel(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request disbursement", description = "Maker step; cash is paid from the requester's till")
    @Permission(name = "Request Loan Disbursement", code = "REQUEST_LOAN_DISBURSEMENT")
    @PostMapping("/{id}/disbursement")
    public ResponseEntity<?> requestDisbursement(@PathVariable UUID id, @RequestBody @Valid DisbursementRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.requestDisbursement(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Authorise disbursement", description = "Checker; creates the loan, schedule and journal")
    @RequiresStepUp
    @Permission(name = "Authorise Loan Disbursement", code = "AUTHORISE_LOAN_DISBURSEMENT")
    @PostMapping("/{id}/disbursement/authorise")
    public ResponseEntity<?> authorise(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.authoriseDisbursement(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send the disbursement back")
    @Permission(name = "Reject Loan Disbursement", code = "REJECT_LOAN_DISBURSEMENT")
    @PostMapping("/{id}/disbursement/reject")
    public ResponseEntity<?> rejectDisbursement(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(applicationService.rejectDisbursement(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Report the field verification visit", description = "GPS of home and business, photos and signed form, assets and references confirmed, findings, outcome (BP-17)")
    @Permission(name = "Report Field Verification", code = "REPORT_FIELD_VERIFICATION")
    @PostMapping("/{id}/field-verification")
    public ResponseEntity<?> reportVisit(@PathVariable UUID id, @RequestBody tz.com.microfinace.loans.services.FieldVerificationService.VisitReport body, Authentication authentication) {
        return apiResponseUtil.getResponse(fieldVerification.report(id, body, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Field verification visits of an application")
    @Permission(name = "View Field Verification", code = "VIEW_FIELD_VERIFICATION")
    @GetMapping("/{id}/field-verification")
    public ResponseEntity<?> visits(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(fieldVerification.visits(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
