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

/** Repayment reversals (BP-23). */
@Tag(name = "Loan Transaction Controller", description = "Reversal of repayments with maker-checker")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loan-transactions")
public class LoanTransactionController {
    private final LoanService loanService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Reversals waiting for approval")
    @Permission(name = "View Pending Loan Reversals", code = "VIEW_PENDING_LOAN_REVERSALS")
    @GetMapping("/pending-reversals")
    public ResponseEntity<?> pending(Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.getPendingReversals(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a reversal", description = "The latest repayment of a loan")
    @Permission(name = "Request Loan Repayment Reversal", code = "REQUEST_LOAN_REPAYMENT_REVERSAL")
    @PostMapping("/{id}/reversal")
    public ResponseEntity<?> requestReversal(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.requestReversal(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a reversal", description = "Never by the requester")
    @RequiresStepUp
    @Permission(name = "Approve Loan Repayment Reversal", code = "APPROVE_LOAN_REPAYMENT_REVERSAL")
    @PostMapping("/{id}/reversal/approve")
    public ResponseEntity<?> approveReversal(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.approveReversal(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a reversal")
    @Permission(name = "Reject Loan Repayment Reversal", code = "REJECT_LOAN_REPAYMENT_REVERSAL")
    @PostMapping("/{id}/reversal/reject")
    public ResponseEntity<?> rejectReversal(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.rejectReversal(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
