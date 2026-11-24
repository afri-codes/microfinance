package tz.com.microfinace.eod.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Provisioning rates per class, in percent, and the provision accounts. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class EodSettingsDto {
    @NotNull @DecimalMin("0") @DecimalMax("100")
    private BigDecimal currentRate;
    @NotNull @DecimalMin("0") @DecimalMax("100")
    private BigDecimal especiallyMentionedRate;
    @NotNull @DecimalMin("0") @DecimalMax("100")
    private BigDecimal substandardRate;
    @NotNull @DecimalMin("0") @DecimalMax("100")
    private BigDecimal doubtfulRate;
    @NotNull @DecimalMin("0") @DecimalMax("100")
    private BigDecimal lossRate;
    @NotBlank @Size(max = 40)
    private String provisionExpenseAccount;
    @NotBlank @Size(max = 40)
    private String allowanceAccount;
}
