package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** For end-of-day: the active portfolio, its ledger accounts and the items that hold back the day's close. */
public interface LoanPortfolio {

    /**
     * @param deferredFeeAccount,deferredFees fees deferred under EIR not yet released (BP-55)
     * @param maturityDate                     for IFRS 9 ECL (lifetime horizon)
     */
    record LoanPosition(UUID loanId, String loanNo, UUID branchId, UUID productId, String currency, String portfolioAccount,
                        String receivableAccount, BigDecimal principalOutstanding, BigDecimal interestReceivable, int dpd,
                        String deferredFeeAccount, BigDecimal deferredFees, java.time.LocalDate maturityDate, UUID customerId, String suspenseAccount,
                        BigDecimal interestSuspended, int classificationDpd, String deferredProfitAccount, BigDecimal deferredProfit) {
        public LoanPosition(UUID loanId, String loanNo, UUID branchId, UUID productId, String currency, String portfolioAccount, String receivableAccount,
                            BigDecimal principalOutstanding, BigDecimal interestReceivable, int dpd, String deferredFeeAccount, BigDecimal deferredFees,
                            java.time.LocalDate maturityDate, UUID customerId, String suspenseAccount, BigDecimal interestSuspended, int classificationDpd) {
            this(loanId, loanNo, branchId, productId, currency, portfolioAccount, receivableAccount, principalOutstanding, interestReceivable, dpd,
                    deferredFeeAccount, deferredFees, maturityDate, customerId, suspenseAccount, interestSuspended, classificationDpd, null, BigDecimal.ZERO);
        }

        public LoanPosition(UUID loanId, String loanNo, UUID branchId, UUID productId, String currency, String portfolioAccount, String receivableAccount,
                            BigDecimal principalOutstanding, BigDecimal interestReceivable, int dpd, String deferredFeeAccount, BigDecimal deferredFees,
                            java.time.LocalDate maturityDate, UUID customerId, String suspenseAccount, BigDecimal interestSuspended) {
            this(loanId, loanNo, branchId, productId, currency, portfolioAccount, receivableAccount, principalOutstanding, interestReceivable, dpd,
                    deferredFeeAccount, deferredFees, maturityDate, customerId, suspenseAccount, interestSuspended, dpd);
        }

        public LoanPosition(UUID loanId, String loanNo, UUID branchId, UUID productId, String currency, String portfolioAccount, String receivableAccount,
                            BigDecimal principalOutstanding, BigDecimal interestReceivable, int dpd, String deferredFeeAccount, BigDecimal deferredFees,
                            java.time.LocalDate maturityDate, UUID customerId) {
            this(loanId, loanNo, branchId, productId, currency, portfolioAccount, receivableAccount, principalOutstanding, interestReceivable, dpd,
                    deferredFeeAccount, deferredFees, maturityDate, customerId, null, BigDecimal.ZERO);
        }

        public LoanPosition(UUID loanId, String loanNo, UUID branchId, UUID productId, String currency, String portfolioAccount,
                            String receivableAccount, BigDecimal principalOutstanding, BigDecimal interestReceivable, int dpd) {
            this(loanId, loanNo, branchId, productId, currency, portfolioAccount, receivableAccount, principalOutstanding, interestReceivable, dpd,
                    null, BigDecimal.ZERO, null, null, null, BigDecimal.ZERO);
        }
    }

    List<LoanPosition> activeLoans(UUID tenantId);

    /** Disbursements and repayment reversals waiting for a second person. */
    List<String> openItems(UUID tenantId);

    List<UUID> tenantsWithActiveLoans();

    /** Runs the loans part of end-of-day (interest due, penalties, days past due) for a completed date. */
    List<String> runEndOfDay(UUID tenantId, java.time.LocalDate date, UUID actorId);

    /** For notifications: a loan's balance and next instalment. */
    record LoanSummary(UUID loanId, String loanNo, UUID customerId, String currency, BigDecimal outstanding, java.time.LocalDate nextDueDate,
                       BigDecimal nextDueAmount) {
    }

    java.util.Optional<LoanSummary> summary(UUID tenantId, UUID loanId);

    /** An unpaid instalment for reminders: due on the date asked for (or overdue since it). */
    record DueInstalment(UUID loanId, String loanNo, UUID customerId, String currency, java.time.LocalDate dueDate, BigDecimal amountDue) {
    }

    /** Unpaid instalments of active loans due on that date. */
    List<DueInstalment> unpaidDueOn(UUID tenantId, java.time.LocalDate dueDate);

    /** For payments: the loan with this number. */
    java.util.Optional<UUID> loanIdByNumber(UUID tenantId, String loanNo);

    /** For payments: the customer's active loans. */
    List<UUID> activeLoansOf(UUID tenantId, UUID customerId);

    /** For IFRS 9 (BP-54): each loan's stage from an approved ECL run. */
    void recordIfrs9Stages(UUID tenantId, java.util.Map<UUID, Integer> stages);

    /** For collections (BP-27): an active loan in arrears. */
    record Overdue(UUID loanId, String loanNo, UUID customerId, UUID branchId, UUID officerId, String currency, int dpd, BigDecimal amountOverdue,
                   BigDecimal principalOutstanding) {
    }

    List<Overdue> overdueLoans(UUID tenantId);

    /** For collections: what the customer paid on the loan since a time (repayments, settlements, recoveries). */
    BigDecimal repaidSince(UUID tenantId, UUID loanId, java.time.LocalDateTime since);

    /** ACTIVE, CLOSED or WRITTEN_OFF; empty if no such loan. */
    java.util.Optional<String> status(UUID tenantId, UUID loanId);

    record GuarantorContact(String name, String phone, String relationship, BigDecimal guaranteedAmount) {
    }

    /** For collections (BP-28 step 5): the guarantors who accepted. */
    List<GuarantorContact> guarantors(UUID tenantId, UUID loanId);

    /** Accepted guarantors who are customers: customer id to the amount each guaranteed (BP-28 step 5). */
    java.util.Map<UUID, BigDecimal> guarantorLiabilities(UUID tenantId, UUID loanId);

    /**
     * A group member's loan taken through the group (BP-32): what is due by a date (arrears included), what is
     * overdue, and the member's record (instalments due so far and how many were paid by their due date).
     */
    record GroupMemberLoan(UUID loanId, String loanNo, UUID customerId, String currency, String status, int dpd, BigDecimal principal,
                           BigDecimal outstanding, BigDecimal dueBy, BigDecimal overdue, BigDecimal principalOverdue30, int instalmentsDue,
                           int paidOnTime, java.time.LocalDate disbursedOn, java.time.LocalDate maturityDate) {
    }

    List<GroupMemberLoan> groupLoans(UUID tenantId, UUID groupId, java.time.LocalDate dueBy);

    /** Summaries of the active loans of these customers, in bulk (the field app's download, BP-31). */
    List<LoanSummary> activeSummaries(UUID tenantId, java.util.Set<UUID> customerIds);
}
