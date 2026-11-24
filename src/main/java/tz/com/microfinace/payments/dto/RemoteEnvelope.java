package tz.com.microfinace.payments.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** payment-service's response envelope. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RemoteEnvelope {
    private String status;
    private Integer statusCode;
    private String message;
    private RemotePayment data;
}
