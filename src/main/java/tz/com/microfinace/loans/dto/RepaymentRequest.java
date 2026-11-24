package tz.com.microfinace.loans.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.loans.entities.Channel;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A repayment. Send an Idempotency-Key header (or externalRef) so a retry is not applied twice. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RepaymentRequest {
    @NotNull
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    @NotNull
    private Channel channel;
    /** Receipt of the channel; required for mobile money and bank. */
    @Size(max = 100)
    private String externalRef;
    @Size(max = 300)
    private String narration;
}
