package tz.com.microfinace.documentGeneration.services;

import afriUtils.dto.SmsBody;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Sends the signing code straight to notification-service. Not through the notification log: that keeps message bodies,
 * and a signing code must not be stored anywhere but as a hash.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OfferSms {
    private final RabbitTemplate rabbitTemplate;

    @Value("${microfinance.trans.queues.smsout.name}")
    private String smsOutQueue;
    @Value("${notification.sms.client-id:${NOTIFICATION_SMS_CLIENT_ID:}}")
    private String smsClientId;
    @Value("${notification.sms.client-secret:${NOTIFICATION_SMS_CLIENT_SECRET:}}")
    private String smsClientSecret;

    public boolean configured() {
        return smsClientId != null && !smsClientId.isBlank() && smsClientSecret != null && !smsClientSecret.isBlank();
    }

    public void send(String phone, String message) {
        SmsBody sms = new SmsBody();
        sms.setClientId(smsClientId);
        sms.setClientSecret(smsClientSecret);
        sms.setMessage(message);
        sms.setSenderMobileNumber(List.of(phone.replaceAll("[^0-9]", "")));
        rabbitTemplate.convertAndSend(smsOutQueue, sms);
    }
}
