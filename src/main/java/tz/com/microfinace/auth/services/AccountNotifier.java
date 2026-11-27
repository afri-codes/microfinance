package tz.com.microfinace.auth.services;

import afriUtils.dto.SmsBody;
import afriUtils.dto.TemplatedEmail;
import afriUtils.enums.EmailType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import tz.com.microfinace.auth.entities.User;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Account emails and SMS, delivered by notification-service through its RabbitMQ queues (templated_emails_queue,
 * smsout_queue). Templates and their {{placeholders}} live in notification-service. A failed send is logged, never fatal.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AccountNotifier {
    private final RabbitTemplate rabbitTemplate;

    @Value("${microfinance.trans.queues.templated.email}")
    private String templatedEmailQueue;
    @Value("${microfinance.trans.queues.smsout.name}")
    private String smsOutQueue;
    @Value("${uaa.account.activation.url}")
    private String activationUrl;
    @Value("${uaa.password.reset.url}")
    private String resetPasswordUrl;
    /** SMS client registered in notification-service; SMS is skipped while these are not configured. */
    @Value("${notification.sms.client-id:${NOTIFICATION_SMS_CLIENT_ID:}}")
    private String smsClientId;
    @Value("${notification.sms.client-secret:${NOTIFICATION_SMS_CLIENT_SECRET:}}")
    private String smsClientSecret;

    /** Activation link and code for an approved user who has not set a password yet. */
    public void sendActivation(User user, String rawToken, String code) {
        Map<String, Object> props = new HashMap<>();
        props.put("name", HtmlUtils.htmlEscape(String.valueOf(user.getName())));
        props.put("activationLink", activationUrl + "?token=" + rawToken);
        props.put("activationCode", code);
        sendEmail(user, EmailType.ACCOUNT_ACTIVATION, "Activate your account", props);
        if (user.getMobileNumber() != null && !user.getMobileNumber().isBlank()) {
            if (smsClientId == null || smsClientId.isBlank() || smsClientSecret == null || smsClientSecret.isBlank()) {
                // notification-service rejects SMS without a registered client, and would keep redelivering it
                log.warn("Activation SMS for user {} not sent: NOTIFICATION_SMS_CLIENT_ID / NOTIFICATION_SMS_CLIENT_SECRET are not set",
                        user.getId());
                return;
            }
            SmsBody sms = new SmsBody();
            sms.setClientId(smsClientId);
            sms.setClientSecret(smsClientSecret);
            sms.setMessage(String.format("Hello %s, your account is ready. Username: %s. Activation code: %s",
                    user.getFirstName() == null ? user.getName() : user.getFirstName(), user.getEmail(), code));
            sms.setSenderMobileNumber(List.of(user.getMobileNumber().replaceAll("[^0-9]", "")));
            send(smsOutQueue, sms, "activation SMS", user);
        }
    }

    /** Whether SMS can be sent at all (a notification-service SMS client is configured). */
    public boolean smsConfigured() {
        return smsClientId != null && !smsClientId.isBlank() && smsClientSecret != null && !smsClientSecret.isBlank();
    }

    /** Sign-in code by SMS (FR-IAM-01); false when SMS is not configured or the user has no mobile number. */
    public boolean sendMfaCode(User user, String code) {
        if (!smsConfigured() || user.getMobileNumber() == null || user.getMobileNumber().isBlank()) return false;
        SmsBody sms = new SmsBody();
        sms.setClientId(smsClientId);
        sms.setClientSecret(smsClientSecret);
        sms.setMessage("Your sign-in code is " + code + ". It expires in 5 minutes. Never share it; staff will never ask for it.");
        sms.setSenderMobileNumber(List.of(user.getMobileNumber().replaceAll("[^0-9]", "")));
        send(smsOutQueue, sms, "sign-in code SMS", user);
        return true;
    }

    public void sendPasswordReset(User user, String rawToken) {
        Map<String, Object> props = new HashMap<>();
        props.put("name", HtmlUtils.htmlEscape(String.valueOf(user.getName())));
        props.put("resetUrl", resetPasswordUrl + rawToken);
        sendEmail(user, EmailType.PASSWORD_RESET, "Account password reset link", props);
    }

    /** A notice to an institution's billing or admin address (invoices, usage warnings; BP-02), not to a user account. */
    public void sendNotice(String to, java.util.UUID tenantId, String subject, String text) {
        if (to == null || to.isBlank()) return;
        TemplatedEmail email = new TemplatedEmail();
        email.setEmailType(EmailType.INVOICE);
        email.setTo(to);
        email.setSubject(subject);
        Map<String, Object> props = new java.util.HashMap<>();
        props.put("subject", subject);
        props.put("message", text);
        email.setProperties(props);
        if (tenantId != null) email.setCompanyId(tenantId.toString());
        try {
            rabbitTemplate.convertAndSend(templatedEmailQueue, email);
        } catch (Exception e) {
            log.error("Could not queue notice '{}' to {}: {}", subject, to, e.getMessage());
        }
    }

    private void sendEmail(User user, EmailType type, String subject, Map<String, Object> props) {
        TemplatedEmail email = new TemplatedEmail();
        email.setEmailType(type);
        email.setTo(user.getEmail());
        email.setSubject(subject);
        email.setProperties(props);
        if (user.getTenantId() != null) {
            email.setCompanyId(user.getTenantId().toString());
        }
        send(templatedEmailQueue, email, type + " email", user);
    }

    private void send(String queue, Object message, String what, User user) {
        try {
            rabbitTemplate.convertAndSend(queue, message);
        } catch (Exception e) {
            log.error("Could not queue {} for user {}: {}", what, user.getId(), e.getMessage());
        }
    }
}
