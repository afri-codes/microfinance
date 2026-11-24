package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A new cash limit; applied when a different user approves. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CashLimitRequest {
    @NotNull
    @PositiveOrZero
    private BigDecimal amount;
    @NotBlank
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    @NotBlank
    @Size(max = 500)
    private String reason;
}
