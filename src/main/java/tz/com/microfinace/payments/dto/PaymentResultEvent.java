package tz.com.microfinace.payments.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A final payment result published by payment-service on <system>.payment.results. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PaymentResultEvent {
    private String eventId;
    private String system;
    private String reference;
    private Integer attempt;
    private String paymentReference;
    /** SUCCESS, FAILED, CANCELLED or REFUNDED. */
    private String status;
    private BigDecimal amount;
    private String currency;
    private String provider;
    private String transactionId;
    private String providerReference;
    private String channel;
    private String message;
    private String method;
    /** ISO-8601; SUCCESS only. */
    private String paidAt;
    private String failureReason;
    private String timestamp;
}
