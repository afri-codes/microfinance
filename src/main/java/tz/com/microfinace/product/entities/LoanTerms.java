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

/** Core terms of a loan product (BP-05 step 2, FR-PRD-01). Rates are nominal annual percentages; tenure counts instalments. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class LoanTerms {
    @NotNull
    @Positive
    @Column(name = "min_amount", precision = 19, scale = 2)
    private BigDecimal minAmount;
    @NotNull
    @Positive
    @Column(name = "max_amount", precision = 19, scale = 2)
    private BigDecimal maxAmount;
    @NotNull
    @Min(1)
    @Column(name = "min_tenure")
    private Integer minTenure;
    @NotNull
    @Min(1)
    @Max(1200)
    @Column(name = "max_tenure")
    private Integer maxTenure;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method")
    private InterestMethod interestMethod;
    @NotNull
    @DecimalMin("0")
    @DecimalMax("1000")
    @Column(name = "min_rate", precision = 9, scale = 4)
    private BigDecimal minRate;
    @NotNull
    @DecimalMin("0")
    @DecimalMax("1000")
    @Column(name = "max_rate", precision = 9, scale = 4)
    private BigDecimal maxRate;
    /** Rate offered unless the officer picks another inside the range; a fixed-rate product has min = default = max. */
    @NotNull
    @DecimalMin("0")
    @DecimalMax("1000")
    @Column(name = "default_rate", precision = 9, scale = 4)
    private BigDecimal defaultRate;
    /** 365 or 360; used for daily interest. */
    @Column(name = "days_in_year")
    private Integer daysInYear;
    /** Leading instalments that pay interest only. */
    @Min(0)
    @Column(name = "grace_periods")
    private Integer gracePeriods;
    /** Days between disbursement and the start of the schedule; interest for them is added to the first instalment. */
    @Min(0)
    @Max(366)
    @Column(name = "moratorium_days")
    private Integer moratoriumDays;
    @Min(0)
    @Max(10)
    @Column(name = "guarantors_required")
    private Integer guarantorsRequired;
    @Column(name = "collateral_required")
    private Boolean collateralRequired;
    /** Due dates on a weekend or holiday move to the next business day (BP-22). */
    @Column(name = "business_day_due_dates")
    private Boolean businessDayDueDates;
    /** Step-up schedule (equal instalments only): instalments rise by this percentage every {@link #stepUpEveryPeriods}. */
    @Min(0)
    @Max(100)
    @Column(name = "step_up_percent", precision = 7, scale = 4)
    private BigDecimal stepUpPercent;
    @Min(1)
    @Column(name = "step_up_every_periods")
    private Integer stepUpEveryPeriods;
    /** The approved amount may be paid out in tranches (BP-22). */
    @Column(name = "tranches_allowed")
    private Boolean tranchesAllowed;
    /** A field officer visits home and business before the application is recommended (BP-17 step 8). */
    @Column(name = "field_verification_required")
    private Boolean fieldVerificationRequired;

    public LoanTerms(BigDecimal minAmount, BigDecimal maxAmount, Integer minTenure, Integer maxTenure, InterestMethod interestMethod, BigDecimal minRate,
                     BigDecimal maxRate, BigDecimal defaultRate, Integer daysInYear, Integer gracePeriods, Integer moratoriumDays, Integer guarantorsRequired,
                     Boolean collateralRequired) {
        this(minAmount, maxAmount, minTenure, maxTenure, interestMethod, minRate, maxRate, defaultRate, daysInYear, gracePeriods, moratoriumDays,
                guarantorsRequired, collateralRequired, null, null, null, null, null);
    }
}
