package tz.com.microfinace.accounting.repositories;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Posted totals of one account at one branch in one currency: {@code debit} and {@code credit} in the base currency
 * (what balances and reports add up), {@code currencyDebit} and {@code currencyCredit} in the lines' own currency.
 */
public record AccountTotals(UUID accountId, UUID orgUnitId, String currency, BigDecimal debit, BigDecimal credit, BigDecimal currencyDebit,
                            BigDecimal currencyCredit) {

    /** Debit minus credit, in the base currency. */
    public BigDecimal net() {
        return debit.subtract(credit);
    }

    /** Debit minus credit, in the lines' currency. */
    public BigDecimal currencyNet() {
        return currencyDebit.subtract(currencyCredit);
    }
}
