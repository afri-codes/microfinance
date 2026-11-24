package tz.com.microfinace.payments.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Body of POST /api/v2/payments/{provider} on payment-service. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RemotePaymentRequest {
    private String system;
    private String reference;
    private String method;
    private BigDecimal amount;
    private String currency;
    private String description;
    private String customerName;
    private String customerEmail;
    private String phoneNumber;
    private String phone;
    private RemoteCustomer customer;
}
