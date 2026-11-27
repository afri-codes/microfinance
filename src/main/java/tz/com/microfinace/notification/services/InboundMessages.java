package tz.com.microfinace.notification.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.notification.entities.InboundMessage;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.entities.NotificationPreference;
import tz.com.microfinace.notification.entities.NotificationSettings;
import tz.com.microfinace.notification.repositories.InboundMessageRepository;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.notification.repositories.NotificationSettingsRepository;
import tz.com.microfinace.privacy.dto.ConsentDtos;
import tz.com.microfinace.privacy.entities.ConsentChannel;
import tz.com.microfinace.privacy.services.ConsentLedger;
import tz.com.microfinace.privacy.services.ConsentService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Two-way messaging (BP-44). The SMS or WhatsApp provider forwards each customer reply to
 * {@code /api/public/messaging/v1/{institution}/inbound} with the institution's key (integration secret {@code messaging},
 * field {@code inboundKey}). Keywords are answered at once: STOP / ACHA (no reminders, offers withdrawn from the consent
 * ledger), START / ANZA (reminders again), BAL / SALIO (savings balances and the next loan payment). Other text goes to
 * the staff queue. Numbers that are no active customer's are recorded and not answered. A repeated delivery is ignored.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InboundMessages {
    static final Map<String, String> KEYWORDS = Map.of("STOP", "STOP", "ACHA", "STOP", "START", "START", "ANZA", "START", "BAL", "BAL", "SALIO", "BAL");

    private final InboundMessageRepository inboundRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationSettingsRepository settingsRepository;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final IntegrationSecrets secrets;
    private final ConsentLedger consentLedger;
    private final ConsentService consentService;
    private final Notifier notifier;
    @PersistenceContext
    private EntityManager entityManager;

    public record Inbound(String messageId, String from, String text, String channel) {
    }

    public record SettingsRequest(java.time.LocalTime quietFrom, java.time.LocalTime quietTo, Boolean whatsappEnabled) {
    }

    @Transactional
    public InboundMessage receive(String institution, String key, Inbound in) {
        UUID tenantId = tenantService.activeIdByCode(institution).orElseThrow(() -> new AfriException("Unknown institution", ResponseEnum.AUTH_ERROR));
        String expected;
        try {
            expected = secrets.read(tenantId, "messaging", "inbound message key").get("inboundKey");
        } catch (RuntimeException e) {
            expected = null;
        }
        if (expected == null || key == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new AfriException("Not allowed", ResponseEnum.AUTH_ERROR);
        }
        if (in == null || in.messageId() == null || in.messageId().isBlank() || in.from() == null || in.text() == null) {
            throw new AfriException("Give messageId, from and text", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<InboundMessage> seen = inboundRepository.findByTenantIdAndProviderMessageId(tenantId, in.messageId());
        if (seen.isPresent()) return seen.get(); // the provider retried
        String digits = in.from().replaceAll("[^0-9]", "");
        InboundMessage m = new InboundMessage();
        m.setTenantId(tenantId);
        m.setProviderMessageId(in.messageId().trim());
        m.setChannel("WHATSAPP".equalsIgnoreCase(in.channel()) ? "WHATSAPP" : "SMS");
        m.setSenderLastDigits(digits.length() <= 4 ? digits : digits.substring(digits.length() - 4));
        m.setText(in.text().length() > 640 ? in.text().substring(0, 640) : in.text());
        String first = in.text().trim().split("\\s+")[0].toUpperCase(Locale.ROOT);
        m.setKeyword(KEYWORDS.get(first));
        Optional<UUID> customer = customerService.activeIdByPhone(tenantId, in.from());
        if (customer.isEmpty()) {
            m.setStatus(InboundMessage.Status.UNKNOWN_SENDER);
            return inboundRepository.save(m);
        }
        m.setCustomerId(customer.get());
        m = inboundRepository.save(m);
        if (m.getKeyword() == null) {
            m.setStatus(InboundMessage.Status.UNHANDLED);
            return inboundRepository.save(m);
        }
        CustomerContactView c = customerService.getContact(tenantId, customer.get());
        boolean sw = "sw".equals(c.preferredLanguage());
        switch (m.getKeyword()) {
            case "STOP" -> {
                preference(tenantId, customer.get()).setReminders(false);
                if (consentLedger.allows(tenantId, customer.get(), ConsentService.MARKETING)) {
                    consentService.record(customer.get(), new ConsentDtos.ConsentRequest(ConsentService.MARKETING, ConsentDtos.Decision.WITHDRAW, ConsentChannel.SMS,
                            "INBOUND:" + m.getId(), null), new AuthContext(null, tenantId, null, "SYSTEM"));
                }
                reply(m, NotificationEvent.PREFERENCE_CONFIRMED, Map.of("change", sw ? "hutapokea tena vikumbusho wala matangazo; tuma ANZA kuanza tena"
                        : "you will no longer get reminders or offers; reply START to resume"));
            }
            case "START" -> {
                preference(tenantId, customer.get()).setReminders(true);
                reply(m, NotificationEvent.PREFERENCE_CONFIRMED, Map.of("change", sw ? "utapokea vikumbusho tena" : "you will get payment reminders again"));
            }
            case "BAL" -> reply(m, NotificationEvent.BALANCE_REPLY, Map.of("balances", balances(tenantId, customer.get(), sw)));
            default -> { }
        }
        m.setStatus(InboundMessage.Status.HANDLED);
        m.setHandledAt(LocalDateTime.now());
        return inboundRepository.save(m);
    }

    @Transactional(readOnly = true)
    public List<InboundMessage> queue(AuthContext ctx) {
        return inboundRepository.findTop200ByTenantIdAndStatusOrderByCreatedAtDesc(requireTenant(ctx), InboundMessage.Status.UNHANDLED);
    }

    @Transactional
    public InboundMessage close(UUID id, String note, AuthContext ctx) {
        InboundMessage m = inboundRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Message not found", ResponseEnum.NOT_FOUND));
        if (m.getStatus() != InboundMessage.Status.UNHANDLED) throw new AfriException("The message is " + m.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (note == null || note.isBlank()) throw new AfriException("Say how it was handled (called back, complaint logged ...)", ResponseEnum.VALIDATION_ERROR);
        m.setStatus(InboundMessage.Status.CLOSED);
        m.setHandledBy(ctx.userId());
        m.setHandledAt(LocalDateTime.now());
        m.setNote(note.trim());
        return inboundRepository.save(m);
    }

    @Transactional(readOnly = true)
    public NotificationSettings settings(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            NotificationSettings s = new NotificationSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public NotificationSettings saveSettings(SettingsRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || (r.quietFrom() == null) != (r.quietTo() == null)) throw new AfriException("Give both ends of the quiet hours, or neither", ResponseEnum.VALIDATION_ERROR);
        NotificationSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            NotificationSettings x = new NotificationSettings();
            x.setTenantId(tenantId);
            return x;
        });
        s.setQuietFrom(r.quietFrom());
        s.setQuietTo(r.quietTo());
        s.setWhatsappEnabled(Boolean.TRUE.equals(r.whatsappEnabled()));
        s.setUpdatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    /** The customer's choice of SMS or WhatsApp (by staff on the customer's request, or the customer app). */
    @Transactional
    public NotificationPreference setChannel(UUID customerId, String channel, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        customerService.getContact(tenantId, customerId); // this institution's customer
        if (!"SMS".equals(channel) && !"WHATSAPP".equals(channel) && !"PUSH".equals(channel)) {
            throw new AfriException("The channel is SMS, WHATSAPP or PUSH (the customer app; SMS when no device is registered)", ResponseEnum.VALIDATION_ERROR);
        }
        NotificationPreference p = preference(tenantId, customerId);
        p.setChannel(channel);
        return preferenceRepository.save(p);
    }

    private NotificationPreference preference(UUID tenantId, UUID customerId) {
        NotificationPreference p = preferenceRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElseGet(() -> {
            NotificationPreference x = new NotificationPreference();
            x.setTenantId(tenantId);
            x.setCustomerId(customerId);
            x.setReminders(true);
            return x;
        });
        return preferenceRepository.save(p);
    }

    private void reply(InboundMessage m, NotificationEvent event, Map<String, String> values) {
        notifier.notify(m.getTenantId(), m.getCustomerId(), event, "INBOUND:" + m.getId(), values);
    }

    /** Open savings by account (last 4 digits) and the next loan payment. */
    String balances(UUID tenantId, UUID customerId, boolean sw) {
        List<String> parts = new ArrayList<>();
        for (Object[] a : entityManager.createQuery("select s.accountNo, s.currency, s.ledgerBalance from SavingsAccount s where s.tenantId = :t and s.customerId = :c"
                + " and s.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED order by s.accountNo", Object[].class)
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList()) {
            String no = (String) a[0];
            parts.add((sw ? "akiba ..." : "savings ...") + no.substring(Math.max(0, no.length() - 4)) + " " + a[1] + " " + ((BigDecimal) a[2]).toPlainString());
        }
        for (Object[] l : entityManager.createQuery("select l.loanNo, l.currency, min(i.dueDate) from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t"
                + " and l.customerId = :c and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE"
                + " and i.status <> tz.com.microfinace.loans.entities.InstalmentStatus.PAID group by l.loanNo, l.currency", Object[].class)
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList()) {
            parts.add((sw ? "mkopo " : "loan ") + l[0] + (sw ? " rejesho linalofuata " : " next payment due ") + l[2]);
        }
        return parts.isEmpty() ? (sw ? "huna akaunti zilizo wazi" : "you have no open accounts") : String.join("; ", parts);
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
