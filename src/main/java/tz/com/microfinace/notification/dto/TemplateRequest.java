package tz.com.microfinace.notification.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.notification.entities.NotificationEvent;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TemplateRequest {
    @NotNull
    private NotificationEvent event;
    @NotBlank
    @Pattern(regexp = "[a-z]{2}", message = "Use a two-letter language code, e.g. en or sw")
    private String language;
    /** SMS text with {{placeholders}}; at most three SMS parts. */
    @NotBlank
    @Size(max = 480)
    private String body;
}
