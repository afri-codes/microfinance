package tz.com.microfinace.savings.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.savings.dto.*;
import tz.com.microfinace.savings.entities.SavingsAccountStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Savings accounts of the caller's institution (BP-12 to BP-16). */
public interface SavingsService {

    Page<SavingsAccountResponse> searchAccounts(UUID customerId, SavingsAccountStatus status, UUID branchId, Pageable pageable, AuthContext ctx);

    SavingsAccountResponse getAccount(UUID accountId, AuthContext ctx);

    /** Checks the customer's status, KYC tier and the product's eligibility rules and branch availability. */
    SavingsAccountResponse openAccount(OpenAccountRequest request, AuthContext ctx);

    /** Exactly once per idempotency key (or channel reference); the first deposit must reach the minimum opening balance. */
    TransactionResponse deposit(UUID accountId, TransactionRequest request, String idempotencyKey, AuthContext ctx);

    /** Above the institution's limit the withdrawal waits for a different user's approval (status PENDING_APPROVAL). */
    TransactionResponse withdraw(UUID accountId, TransactionRequest request, String idempotencyKey, AuthContext ctx);

    List<TransactionResponse> getPendingWithdrawals(AuthContext ctx);

    TransactionResponse getTransaction(UUID transactionId, AuthContext ctx);

    TransactionResponse approveWithdrawal(UUID transactionId, String comment, AuthContext ctx);

    TransactionResponse rejectWithdrawal(UUID transactionId, String comment, AuthContext ctx);

    /** Reverses a deposit or withdrawal with its fees; never by the user who made it. */
    TransactionResponse reverseTransaction(UUID transactionId, String reason, AuthContext ctx);

    SavingsAccountResponse placeHold(UUID accountId, HoldRequest request, AuthContext ctx);

    /** Never by the user who placed it. */
    SavingsAccountResponse releaseHold(UUID accountId, UUID holdId, String reason, AuthContext ctx);

    BreakQuote breakQuote(UUID accountId, AuthContext ctx);

    /** Ends a term deposit early: accrued interest forfeited, break penalty charged, the rest paid out, account closed. */
    TransactionResponse breakDeposit(UUID accountId, CloseRequest request, AuthContext ctx);

    /** Credits interest, charges the closure fee and pays out the rest. Refused with holds, liens or pending withdrawals. */
    SavingsAccountResponse closeAccount(UUID accountId, CloseRequest request, AuthContext ctx);

    /** Maker step to bring a dormant account back; the customer's KYC must be current. */
    SavingsAccountResponse requestReactivation(UUID accountId, String reason, AuthContext ctx);

    SavingsAccountResponse approveReactivation(UUID accountId, AuthContext ctx);

    StatementResponse statement(UUID accountId, LocalDate from, LocalDate to, AuthContext ctx);
}
