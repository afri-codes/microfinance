package tz.com.microfinace.tenant.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.tenant.entities.InterestMethod;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TenantSettingsDto {
    @NotBlank
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String baseCurrency;
    @NotBlank
    private String timeZone;
    @NotBlank
    @Pattern(regexp = "[a-z]{2}(-[A-Z]{2})?", message = "Use a language code, e.g. sw or en")
    private String localeDefault;
    @NotNull
    @Min(1)
    @Max(12)
    private Integer fiscalYearStartMonth;
    @NotNull
    private InterestMethod interestMethodDefault;
}
