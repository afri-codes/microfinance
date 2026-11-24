package tz.com.microfinace.product.entities;

/** Product categories of BP-05, each belonging to one family. */
public enum ProductCategory {
    INDIVIDUAL_BUSINESS(ProductFamily.LOAN), GROUP_LOAN(ProductFamily.LOAN), SALARY(ProductFamily.LOAN), SCHOOL_FEES(ProductFamily.LOAN),
    EMERGENCY(ProductFamily.LOAN), AGRICULTURAL(ProductFamily.LOAN), ASSET_FINANCING(ProductFamily.LOAN), SME(ProductFamily.LOAN),
    TOP_UP(ProductFamily.LOAN),
    /** Buy now, pay later at a merchant (BP-69): granted at checkout within the customer's limit, paid to the merchant. */
    BNPL(ProductFamily.LOAN),
    COMPULSORY_SAVINGS(ProductFamily.SAVINGS), VOLUNTARY_SAVINGS(ProductFamily.SAVINGS), FIXED_DEPOSIT(ProductFamily.SAVINGS),
    RECURRING_DEPOSIT(ProductFamily.SAVINGS), GOAL_SAVINGS(ProductFamily.SAVINGS), LOCKED_SAVINGS(ProductFamily.SAVINGS),
    GROUP_WALLET(ProductFamily.SAVINGS), DIGITAL_WALLET(ProductFamily.SAVINGS);

    private final ProductFamily family;

    ProductCategory(ProductFamily family) {
        this.family = family;
    }

    public ProductFamily family() {
        return family;
    }
}
