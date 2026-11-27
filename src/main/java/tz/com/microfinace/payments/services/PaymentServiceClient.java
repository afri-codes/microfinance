package tz.com.microfinace.payments.services;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.payments.dto.RemoteEnvelope;
import tz.com.microfinace.payments.dto.RemotePaymentRequest;

/**
 * payment-service (ClickPesa, Selcom): starts payments and reports their status. The URL is set directly
 * (payment.service.url) because this application does not use Eureka; the user's bearer token is forwarded.
 */
@FeignClient(name = "payment-service", url = "${payment.service.url:http://localhost:6009}", configuration = ForwardUserToken.class)
public interface PaymentServiceClient {

    @PostMapping("/api/v2/payments/{provider}")
    RemoteEnvelope create(@PathVariable("provider") String provider, @RequestBody RemotePaymentRequest request);

    /** The latest attempt; payment-service refreshes a pending payment from the provider first. */
    /** A mobile-money payout (B2C); asking again with the same reference returns the same payout, never a second one. */
    @PostMapping("/api/v2/payouts/{provider}")
    tz.com.microfinace.payments.dto.RemotePayoutEnvelope payout(@PathVariable("provider") String provider, @RequestBody tz.com.microfinace.payments.dto.RemotePayoutRequest request);

    @GetMapping("/api/v2/payments/{provider}/{reference}")
    RemoteEnvelope status(@PathVariable("provider") String provider, @PathVariable("reference") String reference, @RequestParam("system") String system);
}
