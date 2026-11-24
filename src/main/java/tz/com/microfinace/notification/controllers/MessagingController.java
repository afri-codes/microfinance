package tz.com.microfinace.notification.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.notification.services.InboundMessages;

import java.util.Map;
import java.util.UUID;

/** Two-way messaging, quiet hours and channel choice (BP-44). */
@Tag(name = "Messaging Controller", description = "Inbound SMS/WhatsApp keywords (STOP, START, BAL), staff queue, quiet hours, WhatsApp")
@RestController
@RequiredArgsConstructor
public class MessagingController {
    private final InboundMessages service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Note(String note) {
    }

    public record ChannelChoice(String channel) {
    }

    @Operation(summary = "A customer's reply (provider callback)", description = "messageId, from, text, channel (SMS/WHATSAPP); header X-Inbound-Key")
    @Permission(name = "Inbound Message", code = "INBOUND_MESSAGE", exempted = true)
    @PostMapping("/api/public/messaging/v1/{institution}/inbound")
    public ResponseEntity<?> inbound(@PathVariable String institution, @RequestHeader(value = "X-Inbound-Key", required = false) String key,
                                     @RequestBody InboundMessages.Inbound body) {
        try {
            var m = service.receive(institution, key, body);
            return ResponseEntity.ok(Map.of("id", m.getId(), "status", m.getStatus()));
        } catch (AfriException e) {
            return ResponseEntity.status(e.getMessage() != null && e.getMessage().startsWith("Give") ? 400 : 401).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Customer messages waiting for staff")
    @Permission(name = "View Inbound Messages", code = "VIEW_INBOUND_MESSAGES")
    @GetMapping("/api/notifications/inbound")
    public ResponseEntity<?> queue(Authentication a) {
        return ok(service.queue(ctx(a)));
    }

    @Operation(summary = "Close a customer message", description = "With how it was handled")
    @Permission(name = "Close Inbound Message", code = "CLOSE_INBOUND_MESSAGE")
    @PostMapping("/api/notifications/inbound/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody Note body, Authentication a) {
        return ok(service.close(id, body == null ? null : body.note(), ctx(a)));
    }

    @Operation(summary = "Messaging settings", description = "Quiet hours and WhatsApp")
    @Permission(name = "View Messaging Settings", code = "VIEW_MESSAGING_SETTINGS")
    @GetMapping("/api/notifications/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(service.settings(ctx(a)));
    }

    @Operation(summary = "Change messaging settings", description = "Quiet hours in the institution's time zone (e.g. 20:00 to 07:00); WhatsApp on or off")
    @Permission(name = "Update Messaging Settings", code = "UPDATE_MESSAGING_SETTINGS")
    @PutMapping("/api/notifications/settings")
    public ResponseEntity<?> saveSettings(@RequestBody InboundMessages.SettingsRequest body, Authentication a) {
        return ok(service.saveSettings(body, ctx(a)));
    }

    @Operation(summary = "A customer's channel", description = "SMS or WHATSAPP, on the customer's request")
    @Permission(name = "Set Customer Message Channel", code = "SET_CUSTOMER_MESSAGE_CHANNEL")
    @PutMapping("/api/notifications/customers/{customerId}/channel")
    public ResponseEntity<?> channel(@PathVariable UUID customerId, @RequestBody ChannelChoice body, Authentication a) {
        return ok(service.setChannel(customerId, body == null ? null : body.channel(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
