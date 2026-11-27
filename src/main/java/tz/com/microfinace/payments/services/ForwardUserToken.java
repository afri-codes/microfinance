package tz.com.microfinace.payments.services;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Calls carry the logged-in user's token (payment-service's integration guide). Work started without a user (the payout
 * retry job) carries a short-lived token of the microfinance service account instead, signed with the shared key.
 */
public class ForwardUserToken {
    static final java.util.UUID SERVICE_ACCOUNT = java.util.UUID.fromString("00000000-0000-0000-0000-00000000f001");

    @Bean
    public RequestInterceptor forwardAuthorization(org.springframework.beans.factory.ObjectProvider<tz.com.microfinace.auth.services.AccessTokenIssuer> issuer) {
        return template -> {
            if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes)) {
                tz.com.microfinace.auth.services.AccessTokenIssuer i = issuer.getIfAvailable();
                if (i != null) template.header("Authorization", "Bearer " + i.issue(new tz.com.microfinace.auth.services.AccessTokenIssuer.Claims(SERVICE_ACCOUNT,
                        "microfinance@service", "microfinance service", "SYSTEM", null, null, null, java.util.List.of(), java.util.List.of(), "en"),
                        java.time.Instant.now().plusSeconds(120)));
                return;
            }
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                String auth = attrs.getRequest().getHeader("Authorization");
                if (auth != null) template.header("Authorization", auth);
                String requestId = attrs.getRequest().getHeader("X-REQUEST-ID");
                if (requestId != null) template.header("X-REQUEST-ID", requestId);
            }
        };
    }
}
