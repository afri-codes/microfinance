package tz.com.microfinace.product.entities;

import tz.com.microfinace.accounting.entities.AccountType;

import java.util.EnumSet;
import java.util.Set;

/** Ledger accounts a product posts to (BP-05 step 8). A missing required mapping blocks publishing (FR-PRD-07). */
public enum GlRole {
    LOAN_PORTFOLIO, INTEREST_RECEIVABLE, INTEREST_INCOME, FEE_INCOME, PENALTY_INCOME, INTEREST_SUSPENSE, LOAN_LOSS_PROVISION,
    WRITE_OFF_EXPENSE,
    /** Loan fees that are part of the yield, until released at the effective interest rate (BP-55); default 2700. */
    DEFERRED_FEE_INCOME,
    SAVINGS_CONTROL, INTEREST_EXPENSE, INTEREST_PAYABLE, WITHHOLDING_TAX_PAYABLE,
    /** Needed only when a fee carries tax (VAT/excise). */
    TAX_PAYABLE,
    /** Islamic (BP-67): Murabaha profit sold but not yet earned, held against the receivable (a contra-asset); default 1276. */
    DEFERRED_PROFIT,
    /** Islamic (BP-67): late-payment charges are given to charity, never income; default 2730. */
    CHARITY_FUND;

    /** The account class the mapped account must be in; null where charts differ (e.g. suspense or allowance kept as contra-assets). */
    public AccountType accountType() {
        return switch (this) {
            case LOAN_PORTFOLIO, INTEREST_RECEIVABLE -> AccountType.ASSET;
            case INTEREST_INCOME, FEE_INCOME, PENALTY_INCOME -> AccountType.INCOME;
            case WRITE_OFF_EXPENSE, INTEREST_EXPENSE -> AccountType.EXPENSE;
            case SAVINGS_CONTROL, INTEREST_PAYABLE, WITHHOLDING_TAX_PAYABLE, TAX_PAYABLE, DEFERRED_FEE_INCOME, CHARITY_FUND -> AccountType.LIABILITY;
            case INTEREST_SUSPENSE, LOAN_LOSS_PROVISION, DEFERRED_PROFIT -> null;
        };
    }

    /** An Islamic financing product: no penalty income; late charges to charity, and Murabaha profit deferred until earned. */
    public static Set<GlRole> requiredFor(IslamicContractType contract) {
        Set<GlRole> roles = EnumSet.copyOf(requiredFor(ProductFamily.LOAN));
        roles.remove(PENALTY_INCOME);
        roles.add(CHARITY_FUND);
        if (contract == IslamicContractType.MURABAHA) roles.add(DEFERRED_PROFIT);
        return roles;
    }

    public static Set<GlRole> requiredFor(ProductFamily family) {
        return family == ProductFamily.LOAN
                ? EnumSet.of(LOAN_PORTFOLIO, INTEREST_RECEIVABLE, INTEREST_INCOME, FEE_INCOME, PENALTY_INCOME, INTEREST_SUSPENSE,
                        LOAN_LOSS_PROVISION, WRITE_OFF_EXPENSE)
                : EnumSet.of(SAVINGS_CONTROL, INTEREST_EXPENSE, INTEREST_PAYABLE, FEE_INCOME, WITHHOLDING_TAX_PAYABLE);
    }
}
