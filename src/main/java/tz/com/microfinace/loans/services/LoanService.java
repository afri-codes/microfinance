package tz.com.microfinace.loans.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.LoanStatus;

import java.util.List;
import java.util.UUID;

/** Disbursed loans: repayments, reversals, payoff and early settlement (BP-23, BP-26). */
public interface LoanService {

    Page<LoanResponse> search(LoanStatus status, UUID customerId, UUID branchId, Pageable pageable, AuthContext ctx);

    /** With schedule and transactions. */
    LoanResponse get(UUID loanId, AuthContext ctx);

    /** Exactly once per idempotency key (or channel reference); allocated in the product's order, oldest instalment first. */
    LoanTransactionResponse repay(UUID loanId, RepaymentRequest request, String idempotencyKey, AuthContext ctx);

    PayoffQuote payoffQuote(UUID loanId, AuthContext ctx);

    /** Pays the quote today and closes the loan; later interest and spread fees are not charged. */
    LoanTransactionResponse settle(UUID loanId, RepaymentRequest request, String idempotencyKey, AuthContext ctx);

    /** Maker step for reversing the latest repayment (bounced payment, wrong loan). */
    LoanTransactionResponse requestReversal(UUID transactionId, String reason, AuthContext ctx);

    List<LoanTransactionResponse> getPendingReversals(AuthContext ctx);

    /** Checker step: the allocations are undone, the schedule restored and the journal mirrored. */
    LoanTransactionResponse approveReversal(UUID transactionId, AuthContext ctx);

    LoanTransactionResponse rejectReversal(UUID transactionId, String comment, AuthContext ctx);
}
