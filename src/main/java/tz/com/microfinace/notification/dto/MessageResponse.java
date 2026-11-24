package tz.com.microfinace.notification.dto;

import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.entities.NotificationMessage;

import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class MessageResponse {
    private UUID id;
    private UUID customerId;
    private NotificationEvent event;
    private String channel;
    /** Masked phone number. */
    private String recipient;
    private String language;
    private String body;
    private MessageStatus status;
    private String reason;
    private LocalDateTime createdAt;

    public static MessageResponse from(NotificationMessage m) {
        String r = m.getRecipient();
        String masked = r == null || r.length() < 4 ? r : "*".repeat(r.length() - 3) + r.substring(r.length() - 3);
        return new MessageResponse(m.getId(), m.getCustomerId(), m.getEvent(), m.getChannel(), masked, m.getLanguage(), m.getBody(), m.getStatus(),
                m.getReason(), m.getCreatedAt());
    }
}
