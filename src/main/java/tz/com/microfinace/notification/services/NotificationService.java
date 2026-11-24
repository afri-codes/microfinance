package tz.com.microfinace.notification.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.notification.dto.*;
import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.entities.NotificationEvent;

import java.util.List;
import java.util.UUID;

/** Templates, customer preferences, the message log and usage (BP-44). */
public interface NotificationService {

    /** The institution's templates plus the built-in wording. */
    List<TemplateResponse> getTemplates(AuthContext ctx);

    /** A draft; only the events' placeholders are allowed. */
    TemplateResponse createTemplate(TemplateRequest request, AuthContext ctx);

    TemplateResponse updateTemplate(UUID templateId, TemplateRequest request, AuthContext ctx);

    /** Checker step; the previously active template of the event and language becomes inactive. */
    TemplateResponse activateTemplate(UUID templateId, AuthContext ctx);

    TemplateResponse deactivateTemplate(UUID templateId, AuthContext ctx);

    /** The text with sample values, its length and SMS parts. */
    PreviewResponse preview(NotificationEvent event, String body, AuthContext ctx);

    PreferenceDto getPreference(UUID customerId, AuthContext ctx);

    PreferenceDto updatePreference(UUID customerId, PreferenceDto request, AuthContext ctx);

    Page<MessageResponse> getMessages(UUID customerId, MessageStatus status, Pageable pageable, AuthContext ctx);

    /** yyyy-MM, default this month. */
    UsageResponse usage(String month, AuthContext ctx);

    /** Sends today's repayment reminders now (also run every morning); returns how many were recorded. */
    int sendReminders(AuthContext ctx);

    /** A marketing message to every open customer; only those with MARKETING consent receive it (BP-48). */
    java.util.Map<String, Integer> promote(String message, AuthContext ctx);
}
