package tz.com.microfinace.product.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Inputs of a simulation (BP-05 step 9); anything left out comes from the version. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SimulationRequest {
    /** Loan amount, or the opening deposit for savings; defaults to the product minimum. */
    @Positive
    private BigDecimal amount;
    /** Instalments (loans) or months (savings); defaults to the product minimum (12 months for open-ended savings). */
    @Min(1) @Max(1200)
    private Integer tenure;
    /** Loans; defaults to the first allowed frequency (MONTHLY when allowed). */
    private RepaymentFrequency frequency;
    /** Annual rate in percent; defaults to the product's default rate. */
    @DecimalMin("0") @DecimalMax("1000")
    private BigDecimal rate;
    /** Disbursement or opening date; defaults to today. */
    private LocalDate startDate;
    /** Recurring deposit added each month (savings). */
    @PositiveOrZero
    private BigDecimal monthlyContribution;
}
