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

/** A late-payment penalty rule of a loan product version (BP-05 step 4). */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ProductPenalty {
    /** Days past due at which the penalty starts. */
    @NotNull
    @Min(1)
    @Column(name = "trigger_dpd", nullable = false)
    private Integer triggerDpd;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "basis", nullable = false)
    private PenaltyBasis basis;
    @NotNull
    @PositiveOrZero
    @Column(name = "penalty_value", nullable = false, precision = 19, scale = 4)
    private BigDecimal value;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false)
    private PenaltyFrequency frequency;
    /** Most that can be charged per instalment; empty = no cap. */
    @PositiveOrZero
    @Column(name = "cap", precision = 19, scale = 2)
    private BigDecimal cap;
    @Min(0)
    @Column(name = "grace_days")
    private Integer graceDays;
}
