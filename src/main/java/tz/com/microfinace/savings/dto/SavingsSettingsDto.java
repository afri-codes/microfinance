package tz.com.microfinace.savings.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SavingsSettingsDto {
    /** Ledger account for cash in tills (default 1120). */
    @NotBlank @Size(max = 40)
    private String cashAccountCode;
    @NotBlank @Size(max = 40)
    private String mobileMoneyAccountCode;
    @NotBlank @Size(max = 40)
    private String bankAccountCode;
    /** Withdrawals above this need a second user's approval; empty = never. */
    @PositiveOrZero
    private BigDecimal withdrawalApprovalLimit;
    /** Cash deposits from this amount need the source of funds; empty = never. */
    @PositiveOrZero
    private BigDecimal largeCashThreshold;
}
