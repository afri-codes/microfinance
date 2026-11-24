package tz.com.microfinace.payments.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A payment as payment-service returns it. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RemotePayment {
    private boolean success;
    private String status;
    private String provider;
    private String method;
    private String system;
    private String reference;
    private String paymentReference;
    private Integer attempt;
    private BigDecimal amount;
    private String currency;
    private String phoneNumber;
    private String paymentUrl;
    private String controlNumber;
    private String channel;
    private String paymentId;
    private String providerReference;
    private String message;
}
