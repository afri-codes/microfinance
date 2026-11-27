package tz.com.microfinace.payments.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** payment-service's answer to a payout request. */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RemotePayoutEnvelope {
    private String status;
    private Integer statusCode;
    private String message;
    private Data data;

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Data {
        private String reference;
        private String clientReference;
        private String status;
        private String providerReference;
        private String providerMessage;
    }
}
