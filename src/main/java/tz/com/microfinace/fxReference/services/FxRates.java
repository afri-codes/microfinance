package tz.com.microfinace.fxReference.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Published FX rates for the other packages (BP-53): mid rates for accounting, customer rates with the spread. */
public interface FxRates {
    /** 1 {@code from} = rate {@code to}, the latest published mid rate on or before the date (1 when the currencies match). */
    BigDecimal mid(LocalDate date, String from, String to);

    /** A customer conversion: the institution buys or sells {@code from} at the mid rate less or plus its spread. */
    Conversion convert(UUID tenantId, LocalDate date, BigDecimal amount, String from, String to);

    /**
     * What a customer pays in {@code payIn} to receive {@code amount} of {@code currency} (a withdrawal paid out in another
     * currency): the institution sells {@code currency} at the mid rate plus its spread. In the result, amount and from
     * are what the customer receives, converted and to what is taken from them.
     */
    Conversion costOf(UUID tenantId, LocalDate date, BigDecimal amount, String currency, String payIn);

    /** The institution's FX gain and loss accounts (revaluation, conversion spread). */
    RevaluationAccounts revaluationAccounts(UUID tenantId);

    record RevaluationAccounts(String gain, String loss) {
    }

    /**
     * @param rate     the customer's rate (1 from = rate to)
     * @param midRate  the mid rate
     * @param spread   the institution's income in the {@code to} currency (converted at mid minus converted at the customer's rate)
     */
    record Conversion(BigDecimal amount, String from, BigDecimal converted, String to, BigDecimal rate, BigDecimal midRate, BigDecimal spread) {
    }
}
