package tz.com.microfinace.savings.controllers;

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
import tz.com.microfinace.savings.dto.*;
import tz.com.microfinace.savings.entities.SavingsAccountStatus;
import tz.com.microfinace.savings.services.*;

import java.time.LocalDate;
import java.util.UUID;

/** Savings transactions: approvals and reversals. */
@Tag(name = "Savings Transaction Controller", description = "Withdrawal approvals and transaction reversals")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/savings-transactions")
public class SavingsTransactionController {
    private final SavingsService savingsService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Withdrawals waiting for approval")
    @Permission(name = "View Pending Savings Withdrawals", code = "VIEW_PENDING_SAVINGS_WITHDRAWALS")
    @GetMapping("/pending")
    public ResponseEntity<?> getPending(Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.getPendingWithdrawals(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Transaction with its fees")
    @Permission(name = "View Savings Transaction", code = "VIEW_SAVINGS_TRANSACTION")
    @GetMapping("/{id}")
    public ResponseEntity<?> getTransaction(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.getTransaction(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a withdrawal", description = "Checks are repeated; never by the user who entered it")
    @Permission(name = "Approve Savings Withdrawal", code = "APPROVE_SAVINGS_WITHDRAWAL")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.approveWithdrawal(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a withdrawal")
    @Permission(name = "Reject Savings Withdrawal", code = "REJECT_SAVINGS_WITHDRAWAL")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.rejectWithdrawal(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reverse a deposit or withdrawal", description = "With its fees and journal; never by the user who made it")
    @RequiresStepUp
    @Permission(name = "Reverse Savings Transaction", code = "REVERSE_SAVINGS_TRANSACTION")
    @PostMapping("/{id}/reverse")
    public ResponseEntity<?> reverse(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.reverseTransaction(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
