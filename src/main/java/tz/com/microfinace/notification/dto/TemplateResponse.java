package tz.com.microfinace.notification.dto;

import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.entities.TemplateStatus;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TemplateResponse {
    /** Empty for built-in wording. */
    private UUID id;
    private NotificationEvent event;
    private String language;
    private String body;
    /** Built-in wording, used when the institution has no active template for the event and language. */
    private boolean builtIn;
    private TemplateStatus status;
    private Set<String> placeholders;
    private UUID createdBy;
    private UUID approvedBy;
    private LocalDateTime approvedAt;
}
