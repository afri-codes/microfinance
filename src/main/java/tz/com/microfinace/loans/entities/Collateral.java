package tz.com.microfinace.loans.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** A security offered for the loan (BP-19 steps 1 to 3). */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class Collateral {
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "collateral_type", nullable = false)
    private CollateralType type;
    @NotBlank
    @Size(max = 300)
    @Column(name = "description", nullable = false, length = 300)
    private String description;
    /** Title deed, registration or serial number. */
    @Size(max = 100)
    @Column(name = "reference", length = 100)
    private String reference;
    @PositiveOrZero
    @Column(name = "market_value", precision = 19, scale = 2)
    private BigDecimal marketValue;
    @PositiveOrZero
    @Column(name = "forced_sale_value", precision = 19, scale = 2)
    private BigDecimal forcedSaleValue;
}
