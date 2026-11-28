package tz.com.microfinace.notification.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.repositories.NotificationMessageRepository;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * SMS delivery receipts from notification-service (BP-44): a message sent is marked DELIVERED, or FAILED with the
 * operator's reason, when the operator reports it. The report is read as plain JSON (its Java type belongs to the other
 * service). Reports are applied once; a later report never moves a final status.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SmsDeliveryReceipts {
    private final NotificationMessageRepository messageRepository;
    private final JsonMapper json = JsonMapper.builder().build();

    @Transactional // apply's own annotation is bypassed on this self-call
    @RabbitListener(queues = "${notification.sms.delivery-queue:sms_delivery_reports}", autoStartup = "${notification.sms.delivery-reports.enabled:true}")
    public void onReport(Message message) {
        apply(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    @Transactional
    public boolean apply(String payload) {
        JsonNode r = json.readTree(payload);
        String ref = r.path("messageId").asText("");
        String status = r.path("status").asText("");
        if (ref.isEmpty() || !(status.equals("DELIVERED") || status.equals("FAILED"))) return false;
        return messageRepository.findFirstByDeliveryRef(ref).filter(m -> m.getStatus() == MessageStatus.QUEUED).map(m -> {
            m.setStatus(MessageStatus.valueOf(status));
            m.setDeliveryReportedAt(LocalDateTime.now());
            if (status.equals("FAILED")) {
                String why = "operator: " + r.path("providerStatus").asText("not delivered");
                m.setReason(why.length() > 300 ? why.substring(0, 300) : why);
            }
            messageRepository.save(m);
            return true;
        }).orElse(false);
    }
}
