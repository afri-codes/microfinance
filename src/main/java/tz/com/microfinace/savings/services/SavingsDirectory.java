package tz.com.microfinace.savings.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** For the loans package: a customer's savings, for the compulsory savings ratio (BP-17 step 2). */
public interface SavingsDirectory {

    /** Ledger balance of the customer's open savings accounts in the currency. */
    BigDecimal totalBalance(UUID tenantId, UUID customerId, String currency);

    /** For end-of-day: customer balances per savings ledger account (the product's SAVINGS_CONTROL). */
    Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId);

    /** For end-of-day: interest accrued in the ledger per interest payable account. */
    Map<String, BigDecimal> interestPayableByLedgerAccount(UUID tenantId);

    /** Withdrawals waiting for a second person. */
    List<String> openItems(UUID tenantId);

    List<UUID> tenantsWithOpenAccounts();

    /** Runs the savings part of end-of-day (accrual, crediting, maturity, fees, dormancy, holds) for a completed date. */
    List<String> runEndOfDay(UUID tenantId, LocalDate date, UUID actorId);

    /** For notifications: an account's current ledger balance and currency. */
    record AccountBalance(BigDecimal balance, String currency) {
    }

    java.util.Optional<AccountBalance> balance(UUID tenantId, UUID accountId);

    /** For payments: the account with this number. */
    java.util.Optional<UUID> accountIdByNumber(UUID tenantId, String accountNo);

    /** For payments: the customer's open accounts. */
    List<UUID> openAccountsOf(UUID tenantId, UUID customerId);

    record AccountSummary(UUID accountId, String accountNo, UUID customerId, String currency, BigDecimal balance) {
    }

    /** The open accounts of these customers, in bulk (the field app's download, BP-31). */
    List<AccountSummary> openAccountsOfCustomers(UUID tenantId, java.util.Set<UUID> customerIds);

    /** For payments: the account holder. */
    UUID customerOf(UUID tenantId, UUID accountId);

    /**
     * For collections (BP-28 step 6), after the offset was approved: takes the amount from the borrower's account for
     * their loan (Dr savings; Cr the offset clearing account) and releases that much of any lien held for the loan.
     * @return the savings transaction id
     */
    UUID offsetForLoan(UUID tenantId, UUID accountId, BigDecimal amount, String loanNo, String reference, UUID actorId);

    /** An account that sweeps deposits to overdue instalments (BP-13 step 6): its holder, currency and what can be taken now. */
    record SweepSource(UUID accountId, String accountNo, UUID customerId, String currency, BigDecimal available) {
    }

    /** The account, if auto-sweep is on and it is open. */
    java.util.Optional<SweepSource> sweepSource(UUID tenantId, UUID accountId);

    /**
     * A credit to, or a debit from, the account against another ledger account (card refunds and fees, chargeback
     * credits): type FEE or ADJUSTMENT. Idempotent by reference. A debit is refused beyond the available balance.
     * @return the savings transaction id
     */
    record Adjustment(UUID accountId, boolean credit, BigDecimal amount, String counterAccountCode, tz.com.microfinace.savings.entities.TransactionType type,
                      String eventType, String narration, String reference) {
    }

    UUID adjust(UUID tenantId, Adjustment a, UUID actorId);

    /** What can be taken from the account now (ledger less holds, liens, minimum balance and pending withdrawals). */
    BigDecimal available(UUID tenantId, UUID accountId);

    /** Turns auto-sweep on or off (the holder's written instruction is on file). */
    void setAutoSweep(UUID tenantId, UUID accountId, boolean on, UUID actorId);
}
