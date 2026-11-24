package tz.com.microfinace.auth.users.services;

import afriUtils.dto.TemplatedEmail;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
@Slf4j
public class AsycUtil {
//    private final NotificationFeignClient notificationFeignClient;

    @Async
    public CompletableFuture<String> sendRegistrationEmail(TemplatedEmail templatedEmail, String authHeader, boolean noAuth) {
        log.info("Sending registration email to {}", templatedEmail.getTo());
        try {
            if (noAuth) {
//                String resp = notificationFeignClient.sendTemplatedEmailNoAuth(templatedEmail);
                String resp = null;
                return CompletableFuture.completedFuture(resp);
            } else {
//                String resp = notificationFeignClient.sendTemplatedEmail(templatedEmail, "Bearer " + authHeader);
                String resp = null;

                return CompletableFuture.completedFuture(resp);
            }


        } catch (Exception e) {
            log.error("Error during email sending", e);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Async
    public CompletableFuture<String> sendResetPasswordEmail(TemplatedEmail templatedEmail, RequestAttributes context) {
        log.info("Sending reset pass email to {}", templatedEmail.getTo());
        try {
            RequestContextHolder.setRequestAttributes(context);
//            String resp = notificationFeignClient.sendTemplatedEmailNoAuth(templatedEmail);
            String resp =null;

            return CompletableFuture.completedFuture(resp);
        } catch (Exception e) {
            log.error("Error during email sending", e);
        }
        return CompletableFuture.completedFuture(null);
    }
}
