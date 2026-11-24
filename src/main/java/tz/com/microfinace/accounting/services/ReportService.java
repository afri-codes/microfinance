package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.dto.AccountStatement;
import tz.com.microfinace.accounting.dto.FinancialStatement;
import tz.com.microfinace.accounting.dto.TrialBalance;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.auth.services.AuthContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Reports read from posted entries only (BP-37 step 4). orgUnitId limits a report to one branch; empty = consolidated.
 * book: IFRS (default, with the IFRS 9 allowance) or REGULATORY (with the regulator's provision), BP-54.
 */
public interface ReportService {

    default TrialBalance trialBalance(LocalDate asOf, UUID orgUnitId, AuthContext ctx) {
        return trialBalance(asOf, orgUnitId, null, ctx);
    }

    TrialBalance trialBalance(LocalDate asOf, UUID orgUnitId, Book book, AuthContext ctx);

    default AccountStatement accountStatement(String accountCode, LocalDate from, LocalDate to, UUID orgUnitId, AuthContext ctx) {
        return accountStatement(accountCode, from, to, orgUnitId, null, ctx);
    }

    AccountStatement accountStatement(String accountCode, LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx);

    default FinancialStatement balanceSheet(LocalDate asOf, UUID orgUnitId, AuthContext ctx) {
        return balanceSheet(asOf, orgUnitId, null, ctx);
    }

    /** Assets = liabilities + equity, with the result not yet closed to retained earnings shown as current earnings. */
    FinancialStatement balanceSheet(LocalDate asOf, UUID orgUnitId, Book book, AuthContext ctx);

    default FinancialStatement incomeStatement(LocalDate from, LocalDate to, UUID orgUnitId, AuthContext ctx) {
        return incomeStatement(from, to, orgUnitId, null, ctx);
    }

    /** Income and expenses between two dates, before year-end closing entries. */
    FinancialStatement incomeStatement(LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx);

    /** Debit minus credit of an account in the base currency; for consolidation and tax reconciliation (no user context). */
    record AccountNet(String code, String name, tz.com.microfinace.accounting.entities.AccountType type, BigDecimal net) {
    }

    /** Net per account: from null = cumulative to the date (all journals), otherwise the period's movements before year-end closing. */
    List<AccountNet> balances(UUID tenantId, LocalDate from, LocalDate to, Book book);

    /**
     * Cash-flow statement, indirect method (BP-37 step 4): the period's profit and the change in each balance-sheet
     * account, as operating, investing (property and equipment) or financing (borrowings, equity) flows, reconciled
     * to the change in cash and cash equivalents. Default: from the start of the year to today.
     */
    FinancialStatement cashFlow(LocalDate from, LocalDate to, UUID orgUnitId, Book book, AuthContext ctx);

    String baseCurrency(UUID tenantId);
}
