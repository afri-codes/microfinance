package tz.com.microfinace.product.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** Terms of a savings product (FR-PRD-04, BP-12 to BP-16). Rates are annual percentages. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class SavingsTerms {
    @PositiveOrZero
    @Column(name = "min_opening_balance", precision = 19, scale = 2)
    private BigDecimal minOpeningBalance;
    /** Kept back from withdrawals: available = ledger - holds - liens - minimum balance. */
    @PositiveOrZero
    @Column(name = "min_balance", precision = 19, scale = 2)
    private BigDecimal minBalance;
    @NotNull
    @DecimalMin("0")
    @DecimalMax("100")
    @Column(name = "savings_rate", precision = 9, scale = 4)
    private BigDecimal interestRate;
    @Enumerated(EnumType.STRING)
    @Column(name = "interest_balance_basis")
    private InterestBalanceBasis interestBalanceBasis;
    @Enumerated(EnumType.STRING)
    @Column(name = "interest_posting_frequency")
    private InterestPostingFrequency interestPostingFrequency;
    @DecimalMin("0")
    @DecimalMax("100")
    @Column(name = "withholding_tax_rate", precision = 9, scale = 4)
    private BigDecimal withholdingTaxRate;
    /** False for locked savings: no withdrawals before maturity. */
    @Column(name = "withdrawals_allowed")
    private Boolean withdrawalsAllowed;
    @Min(0)
    @Column(name = "max_withdrawals_per_month")
    private Integer maxWithdrawalsPerMonth;
    @Positive
    @Column(name = "max_withdrawal_amount", precision = 19, scale = 2)
    private BigDecimal maxWithdrawalAmount;
    /** Term of fixed deposits and locked savings. */
    @Min(1)
    @Max(600)
    @Column(name = "min_term_months")
    private Integer minTermMonths;
    @Min(1)
    @Max(600)
    @Column(name = "max_term_months")
    private Integer maxTermMonths;
    /** Interest forfeited (as a % of the principal) when a term deposit is broken early. */
    @DecimalMin("0")
    @DecimalMax("100")
    @Column(name = "early_withdrawal_penalty_rate", precision = 9, scale = 4)
    private BigDecimal earlyWithdrawalPenaltyRate;
    /** Months without a customer transaction before the account turns dormant (BP-16). */
    @Min(1)
    @Max(120)
    @Column(name = "dormancy_months")
    private Integer dormancyMonths;
}
