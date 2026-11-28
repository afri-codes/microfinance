package tz.com.microfinace.accounting.services;

import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.SystemAccount;

import java.util.List;

import static tz.com.microfinace.accounting.entities.AccountType.*;

/**
 * Starter chart of accounts loaded for a new institution (FR-TEN: seeded from a country pack). It covers the accounts of
 * the default posting templates (BP section 15.3); the institution renames, extends or deactivates accounts as it needs.
 */
final class DefaultChart {

    record Account(String code, String name, AccountType type, String parentCode, boolean header, SystemAccount systemAccount) {
        Account(String code, String name, AccountType type, String parentCode, boolean header) {
            this(code, name, type, parentCode, header, null);
        }
    }

    static final List<Account> ACCOUNTS = List.of(
            new Account("1000", "Assets", ASSET, null, true),
            new Account("1100", "Cash and cash equivalents", ASSET, "1000", true),
            new Account("1110", "Vault cash", ASSET, "1100", false),
            new Account("1120", "Till cash", ASSET, "1100", false),
            new Account("1130", "Bank accounts", ASSET, "1100", false),
            new Account("1140", "Mobile money clearing", ASSET, "1100", false),
            new Account("1150", "Cash in transit", ASSET, "1100", false),
            new Account("1160", "Cash with field officers", ASSET, "1100", false),
            new Account("1170", "Remittance partner settlement", ASSET, "1100", false),
            new Account("1200", "Loans to customers", ASSET, "1000", true),
            new Account("1210", "Loan portfolio - principal", ASSET, "1200", false),
            new Account("1220", "Interest receivable", ASSET, "1200", false),
            new Account("1230", "Fees receivable", ASSET, "1200", false),
            new Account("1240", "Penalties receivable", ASSET, "1200", false),
            new Account("1250", "Credit lines - drawn principal", ASSET, "1200", false),
            new Account("1260", "Credit lines - interest receivable", ASSET, "1200", false),
            new Account("1270", "Murabaha receivable - cost", ASSET, "1200", false),
            new Account("1275", "Murabaha receivable - profit", ASSET, "1200", false),
            new Account("1276", "Deferred Murabaha profit", ASSET, "1200", false),
            new Account("1290", "Loan-loss allowance", ASSET, "1200", false),
            new Account("1300", "Other assets", ASSET, "1000", true),
            new Account("1310", "Teller shortages receivable", ASSET, "1300", false),
            new Account("1320", "Due from branches", ASSET, "1300", false),
            new Account("1330", "Prepayments", ASSET, "1300", false),
            new Account("1340", "Due from group entities", ASSET, "1300", false),
            new Account("1350", "Investment in group entities", ASSET, "1300", false),
            new Account("1360", "Assets bought for Murabaha sale", ASSET, "1300", false),
            new Account("1365", "Ijara assets leased to customers", ASSET, "1300", false),
            new Account("1366", "Musharakah share in assets", ASSET, "1300", false),
            new Account("1367", "Mudarabah capital provided", ASSET, "1300", false),
            new Account("1380", "Recoverable recovery costs", ASSET, "1300", false),
            new Account("1395", "Card chargebacks receivable", ASSET, "1300", false),
            new Account("1400", "Property and equipment", ASSET, "1000", true),
            new Account("1410", "Furniture and equipment", ASSET, "1400", false),
            new Account("1490", "Accumulated depreciation", ASSET, "1400", false),

            new Account("2000", "Liabilities", LIABILITY, null, true),
            new Account("2100", "Customer deposits", LIABILITY, "2000", true),
            new Account("2110", "Voluntary savings", LIABILITY, "2100", false),
            new Account("2120", "Compulsory savings", LIABILITY, "2100", false),
            new Account("2130", "Fixed deposits", LIABILITY, "2100", false),
            new Account("2200", "Interest payable on deposits", LIABILITY, "2000", false),
            new Account("2300", "Taxes payable", LIABILITY, "2000", true),
            new Account("2310", "Withholding tax payable", LIABILITY, "2300", false),
            new Account("2320", "VAT and excise payable", LIABILITY, "2300", false),
            new Account("2400", "Suspense accounts", LIABILITY, "2000", true),
            new Account("2410", "Unidentified receipts suspense", LIABILITY, "2400", false),
            new Account("2415", "Field collections in dispute", LIABILITY, "2400", false),
            new Account("2420", "Interest in suspense", LIABILITY, "2400", false),
            new Account("2430", "Cash overage suspense", LIABILITY, "2400", false),
            new Account("2440", "Data migration clearing", LIABILITY, "2400", false),
            new Account("2450", "Savings offset clearing", LIABILITY, "2400", false),
            new Account("2460", "Loan refinance clearing", LIABILITY, "2400", false),
            new Account("2470", "Group and social funds held", LIABILITY, "2400", false),
            new Account("2480", "Group meeting clearing", LIABILITY, "2400", false),
            new Account("2490", "Agent e-float", LIABILITY, "2400", false),
            new Account("2494", "Card scheme settlement", LIABILITY, "2400", false),
            new Account("2495", "Outbound payments in clearing", LIABILITY, "2400", false),
            new Account("2496", "Mobile money payouts in transit", LIABILITY, "2400", false),
            new Account("2499", "Remittances awaiting credit", LIABILITY, "2400", false),
            new Account("2497", "Payable to input suppliers", LIABILITY, "2000", false),
            new Account("2498", "Payable to BNPL merchants", LIABILITY, "2000", false),
            new Account("2500", "Insurance premiums payable", LIABILITY, "2000", false),
            new Account("2560", "Unclaimed balances payable", LIABILITY, "2000", false),
            new Account("2600", "Due to branches", LIABILITY, "2000", false),
            new Account("2650", "Due to group entities", LIABILITY, "2000", false),
            new Account("2700", "Deferred fee income", LIABILITY, "2000", false),
            new Account("2730", "Charity fund - late payment charges", LIABILITY, "2000", false),
            new Account("2800", "Borrowings", LIABILITY, "2000", false),
            new Account("2900", "Accrued expenses", LIABILITY, "2000", false),

            new Account("3000", "Equity", EQUITY, null, true),
            new Account("3100", "Share capital", EQUITY, "3000", false),
            new Account("3200", "Retained earnings", EQUITY, "3000", false, SystemAccount.RETAINED_EARNINGS),
            new Account("3300", "Reserves", EQUITY, "3000", false),

            new Account("4000", "Income", INCOME, null, true),
            new Account("4100", "Interest income on loans", INCOME, "4000", false),
            new Account("4150", "Interest income on credit lines", INCOME, "4000", false),
            new Account("4160", "Murabaha profit income", INCOME, "4000", false),
            new Account("4170", "Ijara rental income", INCOME, "4000", false),
            new Account("4175", "Musharakah rental income", INCOME, "4000", false),
            new Account("4180", "Mudarabah profit share income", INCOME, "4000", false),
            new Account("4200", "Fee and commission income", INCOME, "4000", false),
            new Account("4250", "Merchant discount income", INCOME, "4000", false),
            new Account("4260", "Remittance and card fee income", INCOME, "4000", false),
            new Account("4300", "Penalty income", INCOME, "4000", false),
            new Account("4400", "Recoveries of written-off loans", INCOME, "4000", false),
            new Account("4600", "Foreign exchange gains", INCOME, "4000", false),
            new Account("4700", "Income from group entities", INCOME, "4000", false),
            new Account("4900", "Other income", INCOME, "4000", false),

            new Account("5000", "Expenses", EXPENSE, null, true),
            new Account("5100", "Interest expense on deposits", EXPENSE, "5000", false),
            new Account("5200", "Loan-loss provision expense", EXPENSE, "5000", false),
            new Account("5300", "Loans written off", EXPENSE, "5000", false),
            new Account("5600", "Foreign exchange losses", EXPENSE, "5000", false),
            new Account("5700", "Charges from group entities", EXPENSE, "5000", false),
            new Account("5400", "Operating expenses", EXPENSE, "5000", true),
            new Account("5410", "Staff costs", EXPENSE, "5400", false),
            new Account("5420", "Rent and utilities", EXPENSE, "5400", false),
            new Account("5430", "Transport and communication", EXPENSE, "5400", false),
            new Account("5440", "Depreciation", EXPENSE, "5400", false),
            new Account("5495", "Mudarabah capital loss", EXPENSE, "5400", false),
            new Account("5450", "Agent commissions", EXPENSE, "5400", false),
            new Account("5480", "Customer refunds and compensation", EXPENSE, "5400", false),
            new Account("5490", "Other operating expenses", EXPENSE, "5400", false));

    private DefaultChart() {
    }
}
