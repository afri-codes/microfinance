package tz.com.microfinace.loans.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LoanSettingsDto {
    /** Up to this amount one approver decides; above it the branch's credit committee votes. Empty = one approver. */
    @PositiveOrZero
    private BigDecimal singleApproverLimit;
    @NotNull
    @DecimalMin("1") @DecimalMax("100")
    private BigDecimal maxInstalmentToIncomePercent;
    @NotNull
    @Min(1) @Max(90)
    private Integer offerValidityDays;
    @NotBlank @Size(max = 40)
    private String cashAccountCode;
    @NotBlank @Size(max = 40)
    private String mobileMoneyAccountCode;
    @NotBlank @Size(max = 40)
    private String bankAccountCode;
    /** Deferred fees after a payment ahead of the schedule: PROPORTIONAL (default) or RELEASE (BP-55). */
    private tz.com.microfinace.loans.entities.EirPrepayment eirPrepayment;
}
