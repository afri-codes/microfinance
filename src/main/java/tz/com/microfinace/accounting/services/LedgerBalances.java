package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.entities.Book;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** For end-of-day and reconciliation: posted balances read from the ledger, in the IFRS book unless a book is given. */
public interface LedgerBalances {

    /** Debit minus credit of every posted line of the account, all dates; orgUnitId limits it to a branch (null = all). */
    BigDecimal balance(UUID tenantId, String accountCode, UUID orgUnitId);

    /** Debit minus credit of the account's lines in one currency, in that currency (subledger reconciliation per currency). */
    BigDecimal balanceIn(UUID tenantId, String accountCode, UUID orgUnitId, String currency);

    /** Debit minus credit of the account per branch. */
    default Map<UUID, BigDecimal> balanceByBranch(UUID tenantId, String accountCode) {
        return balanceByBranch(tenantId, accountCode, Book.IFRS);
    }

    /** Debit minus credit of the account per branch, in one book's view (BP-54: the allowance differs per book). */
    Map<UUID, BigDecimal> balanceByBranch(UUID tenantId, String accountCode, Book book);

    /** Posted debits equal posted credits, in every book. */
    boolean balanced(UUID tenantId);
}
