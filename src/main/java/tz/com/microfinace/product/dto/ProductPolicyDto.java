package tz.com.microfinace.product.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The institution's pricing caps (regulatory limits). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProductPolicyDto {
    /** Highest nominal annual loan rate, in percent; empty = no cap. */
    @DecimalMin("0") @DecimalMax("1000")
    private BigDecimal maxLoanRate;
    /** Highest annual percentage rate including fees, in percent; empty = no cap. */
    @DecimalMin("0") @DecimalMax("1000")
    private BigDecimal maxApr;
}
