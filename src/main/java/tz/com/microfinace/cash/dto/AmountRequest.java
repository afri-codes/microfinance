package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AmountRequest {
    @NotNull
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    /** Bank slip or other reference. */
    @Size(max = 100)
    private String reference;
    @Size(max = 300)
    private String narration;
}
