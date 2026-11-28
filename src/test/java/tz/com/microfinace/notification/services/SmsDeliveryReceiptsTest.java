package tz.com.microfinace.notification.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.entities.NotificationMessage;
import tz.com.microfinace.notification.repositories.NotificationMessageRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmsDeliveryReceiptsTest {
    NotificationMessageRepository repository = mock(NotificationMessageRepository.class);
    SmsDeliveryReceipts receipts = new SmsDeliveryReceipts(repository);

    @Test
    void aReceiptMarksTheMessageOnceAndKeepsTheOperatorsReason() {
        NotificationMessage m = new NotificationMessage();
        m.setStatus(MessageStatus.QUEUED);
        when(repository.findFirstByDeliveryRef("MF1")).thenReturn(Optional.of(m));
        assertThat(receipts.apply("{\"messageId\":\"MF1\",\"recipient\":\"712000111\",\"status\":\"FAILED\",\"providerStatus\":\"UNDELIVERABLE\"}")).isTrue();
        assertThat(m.getStatus()).isEqualTo(MessageStatus.FAILED);
        assertThat(m.getReason()).isEqualTo("operator: UNDELIVERABLE");
        assertThat(m.getDeliveryReportedAt()).isNotNull();
        assertThat(receipts.apply("{\"messageId\":\"MF1\",\"status\":\"DELIVERED\"}")).as("final already").isFalse();
        assertThat(receipts.apply("{\"messageId\":\"MF1\",\"status\":\"PENDING\"}")).isFalse();
        verify(repository, times(1)).save(any());
    }
}
