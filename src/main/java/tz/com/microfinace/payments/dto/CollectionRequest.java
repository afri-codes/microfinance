package tz.com.microfinace.payments.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Collect a repayment or deposit from the customer through payment-service. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CollectionRequest {
    /** Loan number (repayment) or savings account number (deposit). */
    @NotBlank @Size(max = 40)
    private String reference;
    @NotNull @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    /** Phone to send the prompt to; default the customer's phone. */
    @Size(max = 30)
    private String phone;
    /** CLICKPESA (default) or SELCOM. */
    @Pattern(regexp = "CLICKPESA|SELCOM", message = "CLICKPESA or SELCOM")
    private String provider;
    /** MOBILE_MONEY (default, PIN prompt), BILLPAY (control number) or CHECKOUT (payment link). */
    @Pattern(regexp = "MOBILE_MONEY|BILLPAY|CHECKOUT", message = "MOBILE_MONEY, BILLPAY or CHECKOUT")
    private String method;
    /** Needed for Selcom. */
    @Email
    private String email;
}
