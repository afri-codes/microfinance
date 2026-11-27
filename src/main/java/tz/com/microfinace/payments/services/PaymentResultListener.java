package tz.com.microfinace.payments.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tz.com.microfinace.payments.dto.PaymentResultEvent;
import tz.com.microfinace.payments.entities.ProcessedPaymentEvent;
import tz.com.microfinace.payments.repositories.ProcessedPaymentEventRepository;

import java.time.LocalDateTime;

/**
 * Final payment results from payment-service (topic &lt;system&gt;.payment.results). Delivery is at-least-once, so each
 * eventId is applied once; applying a result is itself idempotent too.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PaymentResultListener {
    private final CollectionService collectionService;
    private final MobilePayouts mobilePayouts;
    private final ProcessedPaymentEventRepository processedRepository;

    @KafkaListener(topics = "${payment.service.result-topic:microfinance.payment.results}", groupId = "${payment.service.result-group:microfinance-payment-results}",
            autoStartup = "${payment.service.results.enabled:true}")
    public void onResult(String payload) {
        PaymentResultEvent e;
        try {
            e = collectionService.parse(payload);
        } catch (Exception ex) {
            log.error("Unreadable payment result ignored: {}", ex.getMessage());
            return;
        }
        if (!collectionService.ours(e)) return;
        if (e.getEventId() != null && processedRepository.existsById(e.getEventId())) {
            return; // redelivery
        }
        if ("PAYOUT".equals(e.getMethod())) mobilePayouts.apply(e); // B2C payouts (BP-22, BP-14)
        else collectionService.apply(e);
        if (e.getEventId() != null) {
            processedRepository.save(new ProcessedPaymentEvent(e.getEventId(), LocalDateTime.now()));
        }
    }
}
