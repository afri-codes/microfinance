package tz.com.microfinace.documentGeneration.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Standardised key facts statement (BP-64 step 3): the same sections for every product so customers can compare
 * offers. Amounts are in {@code currency}; the schedule assumes payout on {@code issuedOn} and moves with the real
 * payout date.
 */
public record KeyFacts(String language, String offerNo, String applicationNo, LocalDate issuedOn, LocalDate expiresOn,
                       String lender, String lenderPhone, String lenderEmail, String borrower, String customerNo, String product, String purpose,
                       String currency, BigDecimal amount, BigDecimal netReceived, BigDecimal annualRate, String interestMethod, BigDecimal apr,
                       BigDecimal totalInterest, BigDecimal totalFees, BigDecimal totalPayable, int instalments, String frequency,
                       BigDecimal instalmentAmount, LocalDate firstDueDate, LocalDate lastDueDate, List<Row> schedule, List<Fee> fees,
                       List<String> penalties, String earlyRepayment, BigDecimal refinancePayoff, String refinanceNote, String coolingOff,
                       String islamicContract) {

    /** A Murabaha (BP-67): a sale of an asset at cost plus a fixed profit, not a loan with interest. */
    public boolean murabaha() {
        return "MURABAHA".equals(islamicContract);
    }

    public record Row(int number, LocalDate dueDate, BigDecimal principal, BigDecimal interest, BigDecimal fees, BigDecimal total, BigDecimal balanceAfter) {
    }

    public record Fee(String name, String when, BigDecimal amount) {
    }
}
