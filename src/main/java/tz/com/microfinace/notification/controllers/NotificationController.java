package tz.com.microfinace.notification.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.notification.dto.PreferenceDto;
import tz.com.microfinace.notification.dto.TemplateRequest;
import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.NotificationService;

import java.util.UUID;

/** Customer SMS: templates with approval, preferences, the message log and usage (BP-44). */
@Tag(name = "Notification Controller", description = "Customer SMS templates, preferences, message log, usage and reminders")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService notificationService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Templates", description = "The institution's templates and the built-in wording (English and Swahili)")
    @Permission(name = "View Notification Templates", code = "VIEW_NOTIFICATION_TEMPLATES")
    @GetMapping("/templates")
    public ResponseEntity<?> getTemplates(Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.getTemplates(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Draft a template", description = "Only the event's {{placeholders}} plus name and institution")
    @Permission(name = "Create Notification Template", code = "CREATE_NOTIFICATION_TEMPLATE")
    @PostMapping("/templates")
    public ResponseEntity<?> createTemplate(@RequestBody @Valid TemplateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.createTemplate(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Edit a draft")
    @Permission(name = "Update Notification Template", code = "UPDATE_NOTIFICATION_TEMPLATE")
    @PutMapping("/templates/{id}")
    public ResponseEntity<?> updateTemplate(@PathVariable UUID id, @RequestBody @Valid TemplateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.updateTemplate(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Activate a draft", description = "Never by its author; replaces the active template of that event and language")
    @Permission(name = "Activate Notification Template", code = "ACTIVATE_NOTIFICATION_TEMPLATE")
    @PostMapping("/templates/{id}/activate")
    public ResponseEntity<?> activateTemplate(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.activateTemplate(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Deactivate a template", description = "The built-in wording is used again")
    @Permission(name = "Deactivate Notification Template", code = "DEACTIVATE_NOTIFICATION_TEMPLATE")
    @PostMapping("/templates/{id}/deactivate")
    public ResponseEntity<?> deactivateTemplate(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.deactivateTemplate(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Preview", description = "Text with sample values, length and SMS parts; body empty = built-in wording")
    @Permission(name = "Preview Notification Template", code = "PREVIEW_NOTIFICATION_TEMPLATE")
    @PostMapping("/templates/preview")
    public ResponseEntity<?> preview(@RequestParam NotificationEvent event, @RequestBody(required = false) TemplateRequest request,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.preview(event, request == null ? null : request.getBody(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A customer's preferences")
    @Permission(name = "View Notification Preferences", code = "VIEW_NOTIFICATION_PREFERENCES")
    @GetMapping("/preferences/{customerId}")
    public ResponseEntity<?> getPreference(@PathVariable UUID customerId, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.getPreference(customerId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Set a customer's preferences", description = "Reminders on or off, language")
    @Permission(name = "Update Notification Preferences", code = "UPDATE_NOTIFICATION_PREFERENCES")
    @PutMapping("/preferences/{customerId}")
    public ResponseEntity<?> updatePreference(@PathVariable UUID customerId, @RequestBody @Valid PreferenceDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.updatePreference(customerId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Message log", description = "Sent, skipped (with the reason) and failed messages")
    @Permission(name = "View Notification Messages", code = "VIEW_NOTIFICATION_MESSAGES")
    @GetMapping("/messages")
    public ResponseEntity<?> getMessages(@RequestParam(required = false) UUID customerId, @RequestParam(required = false) MessageStatus status,
                                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.getMessages(customerId, status, PageRequest.of(page, Math.min(size, 100)), ctx(authentication)),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "SMS usage of a month", description = "yyyy-MM, default this month")
    @Permission(name = "View Notification Usage", code = "VIEW_NOTIFICATION_USAGE")
    @GetMapping("/usage")
    public ResponseEntity<?> usage(@RequestParam(required = false) String month, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.usage(month, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send today's repayment reminders now", description = "Also runs every morning; each reminder goes out once")
    @Permission(name = "Send Repayment Reminders", code = "SEND_REPAYMENT_REMINDERS")
    @PostMapping("/reminders")
    public ResponseEntity<?> sendReminders(Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.sendReminders(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send a promotion", description = "Marketing message to every open customer; sent only where MARKETING consent is granted")
    @Permission(name = "Send Promotion", code = "SEND_PROMOTION")
    @PostMapping("/promotions")
    public ResponseEntity<?> promote(@RequestBody java.util.Map<String, String> body, Authentication authentication) {
        return apiResponseUtil.getResponse(notificationService.promote(body.get("message"), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
