package tz.com.microfinace.product.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SimulationResult {
    private String currency;
    private BigDecimal amount;
    private int tenure;
    private String frequency;
    private BigDecimal rate;
    /** Loans: what the customer receives after fees deducted or paid upfront. */
    private BigDecimal netDisbursed;
    private BigDecimal upfrontFees;
    private BigDecimal deductedFees;
    private BigDecimal totalPrincipal;
    private BigDecimal totalInterest;
    private BigDecimal totalFees;
    private BigDecimal totalPayable;
    /** Loans: annual percentage rate including fees (nominal, periodic rate x periods per year). */
    private BigDecimal apr;
    /** Loans: effective annual rate including fees, compounded. */
    private BigDecimal effectiveRate;
    private List<Instalment> schedule;
    /** Savings: month-by-month projection. */
    private List<SavingsMonth> projection;
    /** Savings: interest after tax as a yearly percentage of the money deposited. */
    private BigDecimal effectiveYield;
    private BigDecimal totalTax;
    private List<Posting> samplePostings;
    /** Problems that will block submission, e.g. an APR above the institution's cap. */
    private List<String> warnings;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Instalment {
        private int number;
        private LocalDate dueDate;
        private BigDecimal principal;
        private BigDecimal interest;
        private BigDecimal fees;
        private BigDecimal total;
        private BigDecimal balanceAfter;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class SavingsMonth {
        private int month;
        private BigDecimal deposit;
        private BigDecimal interestAccrued;
        private BigDecimal interestPosted;
        private BigDecimal tax;
        private BigDecimal balance;
    }

    /** One line of a sample journal; account is the mapped code, or the role when not mapped yet. */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Posting {
        private String event;
        private String role;
        private String account;
        private BigDecimal debit;
        private BigDecimal credit;
    }
}
