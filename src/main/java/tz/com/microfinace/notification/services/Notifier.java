package tz.com.microfinace.notification.services;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import tz.com.microfinace.privacy.services.ConsentLedger;
import tz.com.microfinace.privacy.services.ConsentService;

import afriUtils.dto.SmsBody;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.notification.entities.*;
import tz.com.microfinace.notification.repositories.NotificationMessageRepository;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.notification.repositories.NotificationTemplateRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Sends a customer notification once per event key (BP-44): checks preferences, picks the customer's language and the
 * institution's active template (or the built-in wording), and hands the SMS to notification-service, or WhatsApp when the
 * customer chose it and the institution allows it (SMS if WhatsApp fails). Reminders, notices and offers that fall in
 * the institution's quiet hours are DEFERRED to the end of them; receipts and codes go at once. Every attempt is
 * recorded, including those skipped and why. Never throws: a notification must not undo or block the business event.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class Notifier {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.notification.repositories.NotificationSettingsRepository settingsRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WhatsAppGateway whatsApp;

    private final NotificationMessageRepository messageRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PushGateway push;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.notification.repositories.CustomerDeviceRepository deviceRepository;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final RabbitTemplate rabbitTemplate;
    private final ConsentLedger consentLedger;

    @Value("${microfinance.trans.queues.smsout.name}")
    private String smsOutQueue;
    @Value("${notification.sms.client-id:${NOTIFICATION_SMS_CLIENT_ID:}}")
    private String smsClientId;
    @Value("${notification.sms.client-secret:${NOTIFICATION_SMS_CLIENT_SECRET:}}")
    private String smsClientSecret;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<NotificationMessage> notify(UUID tenantId, UUID customerId, NotificationEvent event, String eventKey, Map<String, String> values) {
        try {
            if (messageRepository.existsByTenantIdAndEventKey(tenantId, eventKey)) {
                return Optional.empty(); // already notified
            }
            CustomerContactView customer = customerService.getContact(tenantId, customerId);
            NotificationPreference pref = preferenceRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElse(null);
            String language = language(pref, customer, tenantId);
            NotificationMessage m = new NotificationMessage();
            m.setTenantId(tenantId);
            m.setCustomerId(customerId);
            m.setEvent(event);
            m.setEventKey(eventKey);
            m.setChannel("SMS");
            m.setLanguage(language);
            m.setRecipient(customer.phone() == null ? null : customer.phone().replaceAll("[^0-9]", ""));

            Map<String, String> all = new HashMap<>(values);
            all.putIfAbsent("name", customer.firstName() != null ? customer.firstName() : customer.displayName());
            all.putIfAbsent("institution", institution(tenantId));
            NotificationTemplate template = templateRepository.findByTenantIdAndEventAndLanguageAndStatus(tenantId, event, language, TemplateStatus.ACTIVE)
                    .stream().findFirst().orElse(null);
            String body = template != null ? template.getBody() : DefaultTemplates.body(event, language);
            m.setTemplateId(template == null ? null : template.getId());
            m.setBody(TemplateText.render(body, all));

            String skip = event.marketing() && !consentLedger.allows(tenantId, customerId, ConsentService.MARKETING) ? "no marketing consent"
                    : !event.marketing() && !event.transactional() && pref != null && !pref.isReminders() ? "the customer opted out of reminders"
                    : m.getRecipient() == null || m.getRecipient().isBlank() ? "the customer has no phone number"
                    : planAllowance != null && !planAllowance.hasRoom(tenantId, tz.com.microfinace.common.PlanAllowance.Resource.SMS_PER_MONTH, 1) ? "the plan's SMS allowance for this month is used"
                    : smsClientId == null || smsClientId.isBlank() || smsClientSecret == null || smsClientSecret.isBlank()
                    ? "SMS is not configured (NOTIFICATION_SMS_CLIENT_ID / NOTIFICATION_SMS_CLIENT_SECRET)" : null;
            if (skip != null) {
                m.setStatus(MessageStatus.SKIPPED);
                m.setReason(skip);
            } else {
                LocalDateTime quietEnd = event.transactional() ? null : quietEnd(tenantId);
                if (quietEnd != null) {
                    m.setStatus(MessageStatus.DEFERRED);
                    m.setSendAfter(quietEnd);
                    m.setReason("quiet hours: sent at " + quietEnd.toLocalTime());
                } else {
                    dispatch(m, pref == null ? null : pref.getChannel());
                }
            }
            return Optional.of(messageRepository.save(m));
        } catch (Exception e) {
            log.error("Notification {} for customer {} not recorded: {}", eventKey, customerId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Sends a recorded message: WhatsApp when the customer chose it and the institution allows it, else (or when that
     * fails) SMS through notification-service. Sets the status, channel and time.
     */
    void dispatch(NotificationMessage m, String preferredChannel) {
        if ("PUSH".equals(preferredChannel) && push != null && push.configured() && deviceRepository != null) {
            boolean sent = false;
            for (tz.com.microfinace.notification.entities.CustomerDevice d : deviceRepository.findByTenantIdAndCustomerIdAndActiveTrue(m.getTenantId(), m.getCustomerId())) {
                try {
                    if (push.send(d.getPushToken(), institution(m.getTenantId()), m.getBody())) sent = true;
                    else {
                        d.setActive(false); // the app was removed: the token is dead
                        deviceRepository.save(d);
                    }
                } catch (Exception e) {
                    log.warn("Push to a device of customer {} failed: {}", m.getCustomerId(), e.getMessage());
                }
            }
            if (sent) {
                m.setChannel("PUSH");
                m.setStatus(MessageStatus.QUEUED);
                m.setQueuedAt(LocalDateTime.now());
                return;
            }
            // no live device: falls through to SMS
        }
        if ("WHATSAPP".equals(preferredChannel) && whatsApp != null && whatsApp.configured() && whatsAppAllowed(m.getTenantId())) {
            try {
                whatsApp.send(m.getRecipient(), m.getBody());
                m.setChannel("WHATSAPP");
                m.setStatus(MessageStatus.QUEUED);
                m.setQueuedAt(LocalDateTime.now());
                return;
            } catch (Exception e) {
                log.warn("WhatsApp to customer {} failed ({}); sent by SMS", m.getCustomerId(), e.getMessage());
            }
        }
        m.setChannel("SMS");
        try {
            SmsBody sms = new SmsBody();
            sms.setClientId(smsClientId);
            sms.setClientSecret(smsClientSecret);
            sms.setMessage(m.getBody());
            m.setDeliveryRef("MF" + java.util.UUID.randomUUID().toString().replace("-", ""));
            sms.setMessageId(m.getDeliveryRef()); // the delivery receipt comes back with it
            sms.setSenderMobileNumber(List.of(m.getRecipient()));
            rabbitTemplate.convertAndSend(smsOutQueue, sms);
            m.setStatus(MessageStatus.QUEUED);
            m.setQueuedAt(LocalDateTime.now());
        } catch (Exception e) {
            m.setStatus(MessageStatus.FAILED);
            m.setReason("could not queue: " + e.getMessage());
        }
    }

    /** Scheduled run of {@link #sendDeferred()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @org.springframework.scheduling.annotation.Scheduled(cron = "${notification.deferred-cron:0 */5 * * * *}")
    @SchedulerLock(name = "deferredMessages", lockAtMostFor = "PT4M")
    @Transactional
    public void scheduledSendDeferred() {
        sendDeferred();
    }

    /** Every five minutes: messages held for quiet hours whose time has come. */
    @Transactional
    public int sendDeferred() {
        int n = 0;
        for (NotificationMessage m : messageRepository.findTop500ByStatusAndSendAfterLessThanEqualOrderBySendAfter(MessageStatus.DEFERRED, LocalDateTime.now())) {
            NotificationPreference pref = preferenceRepository.findByTenantIdAndCustomerId(m.getTenantId(), m.getCustomerId()).orElse(null);
            m.setReason(null);
            dispatch(m, pref == null ? null : pref.getChannel());
            messageRepository.save(m);
            n++;
        }
        return n;
    }

    /** When the institution's quiet hours end, if now (in its time zone) falls in them. */
    LocalDateTime quietEnd(UUID tenantId) {
        if (settingsRepository == null) return null;
        NotificationSettings s = settingsRepository.findByTenantId(tenantId).orElse(null);
        if (s == null || s.getQuietFrom() == null) return null;
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        try {
            String tz = tenantService.getSettings(tenantId).getTimeZone();
            if (tz != null && !tz.isBlank()) zone = java.time.ZoneId.of(tz);
        } catch (Exception ignored) {
            // the server's zone
        }
        java.time.ZonedDateTime local = java.time.ZonedDateTime.now(zone);
        LocalDateTime end = QuietHours.endIfQuiet(s.getQuietFrom(), s.getQuietTo(), local.toLocalDateTime());
        return end == null ? null : end.atZone(zone).withZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
    }

    private boolean whatsAppAllowed(UUID tenantId) {
        return settingsRepository != null && settingsRepository.findByTenantId(tenantId).map(x -> Boolean.TRUE.equals(x.getWhatsappEnabled())).orElse(false);
    }

    /** The customer's preference, else the customer record, else the institution's default; only languages with wording. */
    private String language(NotificationPreference pref, CustomerContactView customer, UUID tenantId) {
        List<String> candidates = new ArrayList<>();
        if (pref != null && pref.getLanguage() != null) candidates.add(pref.getLanguage());
        if (customer.preferredLanguage() != null) candidates.add(customer.preferredLanguage());
        try {
            String locale = tenantService.getSettings(tenantId).getLocaleDefault();
            if (locale != null) candidates.add(locale);
        } catch (Exception e) {
            // no settings
        }
        for (String c : candidates) {
            String code = c.trim().toLowerCase(Locale.ROOT);
            code = code.length() > 2 ? code.substring(0, 2) : code;
            if (DefaultTemplates.hasLanguage(code)
                    || !templateRepository.findByTenantIdAndEventAndLanguageAndStatus(tenantId, NotificationEvent.REPAYMENT_POSTED, code, TemplateStatus.ACTIVE).isEmpty()) {
                return code;
            }
        }
        return "en";
    }

    private String institution(UUID tenantId) {
        try {
            return tenantService.getTenant(tenantId).getLegalName();
        } catch (Exception e) {
            return "";
        }
    }
}
