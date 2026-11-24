package tz.com.microfinace.loans.controllers;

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

/** Disbursed loans (BP-23, BP-26). */
@Tag(name = "Loan Controller", description = "Loans, repayments, payoff quotes and early settlement")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loans")
public class LoanController {
    private final LoanService loanService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Search loans")
    @Permission(name = "Search Loans", code = "SEARCH_LOANS")
    @GetMapping
    public ResponseEntity<?> search(@RequestParam(required = false) LoanStatus status,
                                    @RequestParam(required = false) UUID customerId,
                                    @RequestParam(required = false) UUID branchId,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size,
                                    Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.search(status, customerId, branchId, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Loan with schedule and transactions")
    @Permission(name = "View Loan", code = "VIEW_LOAN")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.get(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Repay", description = "Send an Idempotency-Key header (or externalRef); allocated in the product's order, oldest instalment first")
    @Permission(name = "Loan Repayment", code = "LOAN_REPAYMENT")
    @PostMapping("/{id}/repayments")
    public ResponseEntity<?> repay(@PathVariable UUID id, @RequestBody @Valid RepaymentRequest request,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.repay(id, request, idempotencyKey, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Payoff quote", description = "What closes the loan today")
    @Permission(name = "View Loan Payoff Quote", code = "VIEW_LOAN_PAYOFF_QUOTE")
    @GetMapping("/{id}/payoff-quote")
    public ResponseEntity<?> payoffQuote(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.payoffQuote(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Settle early", description = "Pays today's quote and closes the loan")
    @Permission(name = "Settle Loan Early", code = "SETTLE_LOAN_EARLY")
    @PostMapping("/{id}/settlement")
    public ResponseEntity<?> settle(@PathVariable UUID id, @RequestBody @Valid RepaymentRequest request,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   Authentication authentication) {
        return apiResponseUtil.getResponse(loanService.settle(id, request, idempotencyKey, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
