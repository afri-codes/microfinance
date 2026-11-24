package tz.com.microfinace.savings.controllers;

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

/** Savings accounts (BP-12 to BP-16). */
@Tag(name = "Savings Account Controller", description = "Open accounts, deposits, withdrawals, holds, term deposits, closure and statements")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/savings-accounts")
public class SavingsAccountController {
    private final SavingsService savingsService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Search accounts", description = "By customer, status and branch")
    @Permission(name = "Search Savings Accounts", code = "SEARCH_SAVINGS_ACCOUNTS")
    @GetMapping
    public ResponseEntity<?> searchAccounts(@RequestParam(required = false) UUID customerId,
                                            @RequestParam(required = false) SavingsAccountStatus status,
                                            @RequestParam(required = false) UUID branchId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.searchAccounts(customerId, status, branchId, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Account with balances and holds", description = "Available balance = ledger less holds, liens, minimum balance and pending withdrawals")
    @Permission(name = "View Savings Account", code = "VIEW_SAVINGS_ACCOUNT")
    @GetMapping("/{id}")
    public ResponseEntity<?> getAccount(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.getAccount(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Open an account", description = "Active customer, product eligibility and KYC tier checked; PENDING_FUNDING until the first deposit when a minimum applies")
    @Permission(name = "Open Savings Account", code = "OPEN_SAVINGS_ACCOUNT")
    @PostMapping
    public ResponseEntity<?> openAccount(@RequestBody @Valid OpenAccountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.openAccount(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Deposit", description = "Send an Idempotency-Key header (or externalRef): a retry returns the first deposit")
    @Permission(name = "Savings Deposit", code = "SAVINGS_DEPOSIT")
    @PostMapping("/{id}/deposits")
    public ResponseEntity<?> deposit(@PathVariable UUID id, @RequestBody @Valid TransactionRequest request,
                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                      Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.deposit(id, request, idempotencyKey, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Withdraw", description = "Above the approval limit it returns PENDING_APPROVAL and waits for a different user")
    @Permission(name = "Savings Withdrawal", code = "SAVINGS_WITHDRAW")
    @PostMapping("/{id}/withdrawals")
    public ResponseEntity<?> withdraw(@PathVariable UUID id, @RequestBody @Valid TransactionRequest request,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                      Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.withdraw(id, request, idempotencyKey, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Place a hold, lien or freeze")
    @Permission(name = "Place Savings Hold", code = "PLACE_SAVINGS_HOLD")
    @PostMapping("/{id}/holds")
    public ResponseEntity<?> placeHold(@PathVariable UUID id, @RequestBody @Valid HoldRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.placeHold(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Release a hold", description = "Never by the user who placed it")
    @Permission(name = "Release Savings Hold", code = "RELEASE_SAVINGS_HOLD")
    @PostMapping("/{id}/holds/{holdId}/release")
    public ResponseEntity<?> releaseHold(@PathVariable UUID id, @PathVariable UUID holdId, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.releaseHold(id, holdId, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Early break quote", description = "Penalty, forfeited interest and payout if a fixed deposit is broken today")
    @Permission(name = "View Savings Break Quote", code = "VIEW_SAVINGS_BREAK_QUOTE")
    @GetMapping("/{id}/break-quote")
    public ResponseEntity<?> breakQuote(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.breakQuote(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Break a fixed deposit", description = "Interest forfeited, penalty charged, balance paid out, account closed")
    @Permission(name = "Break Term Deposit", code = "BREAK_TERM_DEPOSIT")
    @PostMapping("/{id}/break")
    public ResponseEntity<?> breakDeposit(@PathVariable UUID id, @RequestBody @Valid CloseRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.breakDeposit(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Close an account", description = "Interest credited, closure fee charged, the rest paid out")
    @Permission(name = "Close Savings Account", code = "CLOSE_SAVINGS_ACCOUNT")
    @PostMapping("/{id}/close")
    public ResponseEntity<?> closeAccount(@PathVariable UUID id, @RequestBody @Valid CloseRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.closeAccount(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request reactivation of a dormant account", description = "The customer's KYC must be current")
    @Permission(name = "Request Savings Reactivation", code = "REQUEST_SAVINGS_REACTIVATION")
    @PostMapping("/{id}/reactivation")
    public ResponseEntity<?> requestReactivation(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.requestReactivation(id, request.getReason(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve reactivation", description = "Never by the requester")
    @Permission(name = "Approve Savings Reactivation", code = "APPROVE_SAVINGS_REACTIVATION")
    @PostMapping("/{id}/reactivation/approve")
    public ResponseEntity<?> approveReactivation(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.approveReactivation(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Statement", description = "Opening balance, transactions, closing balance (default: this month)")
    @Permission(name = "View Savings Statement", code = "VIEW_SAVINGS_STATEMENT")
    @GetMapping("/{id}/statement")
    public ResponseEntity<?> statement(@PathVariable UUID id,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       Authentication authentication) {
        return apiResponseUtil.getResponse(savingsService.statement(id, from, to, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
