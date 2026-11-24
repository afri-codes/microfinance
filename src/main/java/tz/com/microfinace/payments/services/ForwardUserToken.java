package tz.com.microfinace.payments.services;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** payment-service has no service tokens: calls carry the logged-in user's token (its integration guide). */
public class ForwardUserToken {

    @Bean
    public RequestInterceptor forwardAuthorization() {
        return template -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                String auth = attrs.getRequest().getHeader("Authorization");
                if (auth != null) template.header("Authorization", auth);
                String requestId = attrs.getRequest().getHeader("X-REQUEST-ID");
                if (requestId != null) template.header("X-REQUEST-ID", requestId);
            }
        };
    }
}
