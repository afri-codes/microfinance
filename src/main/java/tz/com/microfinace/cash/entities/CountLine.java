package tz.com.microfinace.cash.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** Notes or coins of one denomination. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class CountLine {
    @NotNull
    @Positive
    @Column(name = "denomination", nullable = false, precision = 19, scale = 2)
    private BigDecimal denomination;
    @NotNull
    @Min(0)
    @Column(name = "pieces", nullable = false)
    private Integer pieces;

    public BigDecimal total() {
        return denomination.multiply(BigDecimal.valueOf(pieces));
    }
}
