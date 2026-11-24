package tz.com.microfinace.accounting.entities;

/** Account classes of the chart; assets and expenses normally carry a debit balance, the others a credit balance. */
public enum AccountType {
    ASSET, LIABILITY, EQUITY, INCOME, EXPENSE;

    public boolean debitNormal() {
        return this == ASSET || this == EXPENSE;
    }

    /** Income statement accounts, closed to retained earnings at year end. */
    public boolean profitAndLoss() {
        return this == INCOME || this == EXPENSE;
    }
}
