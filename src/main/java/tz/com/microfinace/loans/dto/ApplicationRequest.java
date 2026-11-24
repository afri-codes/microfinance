package tz.com.microfinace.loans.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tz.com.microfinace.loans.entities.ApplicationDocument;
import tz.com.microfinace.loans.entities.Collateral;
import tz.com.microfinace.loans.entities.Guarantor;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A loan application (BP-17). Every save replaces the draft. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationRequest {
    @NotNull
    private UUID customerId;
    @NotNull
    private UUID productId;
    /** Default: the customer's branch. */
    private UUID branchId;
    @NotNull
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    /** Number of instalments. */
    @NotNull
    @Min(1) @Max(1200)
    private Integer tenure;
    @NotNull
    private RepaymentFrequency frequency;
    /** Annual rate in percent; default: the product's default rate. */
    @DecimalMin("0") @DecimalMax("1000")
    private BigDecimal rate;
    @Size(max = 500)
    private String purpose;
    @PositiveOrZero
    private BigDecimal monthlyIncome;
    @PositiveOrZero
    private BigDecimal monthlyExpenses;
    /** Instalments the customer already pays elsewhere each month. */
    @PositiveOrZero
    private BigDecimal otherDebtInstalments;
    private List<@Valid Guarantor> guarantors;
    private List<@Valid Collateral> collateral;
    /** Uploaded files for the product's document checklist. */
    private List<@Valid ApplicationDocument> documents;
}
