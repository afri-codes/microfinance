package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class VaultRequest {
    @NotNull
    private UUID branchId;
    @NotBlank @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "Letters, digits, - and _")
    private String code;
    @NotBlank @Size(max = 150)
    private String name;
    /** Default: the institution's base currency. */
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    @PositiveOrZero
    private BigDecimal insuranceLimit;
}
