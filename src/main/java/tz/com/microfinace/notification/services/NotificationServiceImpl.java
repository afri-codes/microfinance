package tz.com.microfinace.notification.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.notification.dto.*;
import tz.com.microfinace.notification.entities.*;
import tz.com.microfinace.notification.repositories.NotificationMessageRepository;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.notification.repositories.NotificationTemplateRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {
    private static final Map<String, String> SAMPLES = Map.ofEntries(Map.entry("name", "Asha"), Map.entry("institution", "Mwanga Microfinance"),
            Map.entry("accountNo", "SA-261114-K7Q2MX"), Map.entry("loanNo", "LN-261114-YD8FHK"), Map.entry("applicationNo", "LA-261114-AB3CDE"),
            Map.entry("amount", "250,000"), Map.entry("currency", "TZS"), Map.entry("balance", "1,247,640"), Map.entry("outstanding", "905,440.40"),
            Map.entry("nextDueDate", "2026-12-14"), Map.entry("nextDueAmount", "94,559.60"), Map.entry("dueDate", "2026-12-14"),
            Map.entry("amountDue", "94,559.60"), Map.entry("daysOverdue", "3"));

    private final NotificationTemplateRepository templateRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationMessageRepository messageRepository;
    private final CustomerService customerService;
    private final ReminderJob reminderJob;
    private final Notifier notifier;

    @Override
    @Transactional(readOnly = true)
    public List<TemplateResponse> getTemplates(AuthContext ctx) {
        List<TemplateResponse> out = new ArrayList<>(templateRepository.findByTenantIdOrderByEventAscLanguageAsc(requireTenant(ctx)).stream()
                .map(NotificationServiceImpl::response).toList());
        for (NotificationEvent e : NotificationEvent.values()) {
            for (String lang : List.of("en", "sw")) {
                String body = DefaultTemplates.body(e, lang);
                out.add(new TemplateResponse(null, e, lang, body, true, TemplateStatus.ACTIVE, TemplateText.placeholders(body), null, null, null));
            }
        }
        return out;
    }

    @Override
    @Transactional
    public TemplateResponse createTemplate(TemplateRequest r, AuthContext ctx) {
        NotificationTemplate t = new NotificationTemplate();
        t.setTenantId(requireTenant(ctx));
        t.setStatus(TemplateStatus.DRAFT);
        t.setCreatedBy(ctx.userId());
        apply(t, r);
        return response(templateRepository.save(t));
    }

    @Override
    @Transactional
    public TemplateResponse updateTemplate(UUID templateId, TemplateRequest r, AuthContext ctx) {
        NotificationTemplate t = find(templateId, ctx);
        if (t.getStatus() != TemplateStatus.DRAFT) {
            throw new AfriException("Only a draft can be changed; create a new draft", ResponseEnum.VALIDATION_ERROR);
        }
        apply(t, r);
        t.setUpdatedBy(ctx.userId());
        t.setCreatedBy(ctx.userId()); // the last editor is the maker
        return response(templateRepository.save(t));
    }

    @Override
    @Transactional
    public TemplateResponse activateTemplate(UUID templateId, AuthContext ctx) {
        NotificationTemplate t = find(templateId, ctx);
        if (t.getStatus() != TemplateStatus.DRAFT) {
            throw new AfriException("Only a draft can be activated", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(t.getCreatedBy(), ctx.userId());
        templateRepository.findByTenantIdAndEventAndLanguageAndStatus(t.getTenantId(), t.getEvent(), t.getLanguage(), TemplateStatus.ACTIVE)
                .forEach(old -> {
                    old.setStatus(TemplateStatus.INACTIVE);
                    templateRepository.save(old);
                });
        t.setStatus(TemplateStatus.ACTIVE);
        t.setApprovedBy(ctx.userId());
        t.setApprovedAt(LocalDateTime.now());
        return response(templateRepository.save(t));
    }

    @Override
    @Transactional
    public TemplateResponse deactivateTemplate(UUID templateId, AuthContext ctx) {
        NotificationTemplate t = find(templateId, ctx);
        t.setStatus(TemplateStatus.INACTIVE);
        t.setUpdatedBy(ctx.userId());
        return response(templateRepository.save(t));
    }

    @Override
    public PreviewResponse preview(NotificationEvent event, String body, AuthContext ctx) {
        requireTenant(ctx);
        String text = TemplateText.render(body != null && !body.isBlank() ? check(event, body) : DefaultTemplates.body(event, "en"), SAMPLES);
        return new PreviewResponse(text, text.length(), Math.max(1, (text.length() + 159) / 160));
    }

    @Override
    @Transactional(readOnly = true)
    public PreferenceDto getPreference(UUID customerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        customerService.getContact(tenantId, customerId); // not found unless a customer of this institution
        return preferenceRepository.findByTenantIdAndCustomerId(tenantId, customerId)
                .map(p -> new PreferenceDto(p.isReminders(), p.getLanguage())).orElse(new PreferenceDto(true, null));
    }

    @Override
    @Transactional
    public PreferenceDto updatePreference(UUID customerId, PreferenceDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        customerService.getContact(tenantId, customerId);
        NotificationPreference p = preferenceRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElseGet(() -> {
            NotificationPreference fresh = new NotificationPreference();
            fresh.setTenantId(tenantId);
            fresh.setCustomerId(customerId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        p.setReminders(r.getReminders());
        p.setLanguage(r.getLanguage() == null || r.getLanguage().isBlank() ? null : r.getLanguage());
        p.setUpdatedBy(ctx.userId());
        preferenceRepository.save(p);
        return new PreferenceDto(p.isReminders(), p.getLanguage());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MessageResponse> getMessages(UUID customerId, MessageStatus status, Pageable pageable, AuthContext ctx) {
        return messageRepository.search(requireTenant(ctx), customerId, status, pageable).map(MessageResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public UsageResponse usage(String month, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        YearMonth m;
        try {
            m = month == null || month.isBlank() ? YearMonth.now() : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new AfriException("Give the month as yyyy-MM", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDateTime from = m.atDay(1).atStartOfDay(), to = m.atEndOfMonth().atTime(23, 59, 59);
        long parts = messageRepository.search(tenantId, null, MessageStatus.QUEUED, Pageable.unpaged()).stream()
                .filter(x -> !x.getCreatedAt().isBefore(from) && !x.getCreatedAt().isAfter(to))
                .mapToLong(x -> Math.max(1, (x.getBody().length() + 159) / 160)).sum();
        return new UsageResponse(m.toString(), messageRepository.countByTenantIdAndStatusAndCreatedAtBetween(tenantId, MessageStatus.QUEUED, from, to),
                messageRepository.countByTenantIdAndStatusAndCreatedAtBetween(tenantId, MessageStatus.SKIPPED, from, to),
                messageRepository.countByTenantIdAndStatusAndCreatedAtBetween(tenantId, MessageStatus.FAILED, from, to), parts);
    }

    @Override
    public int sendReminders(AuthContext ctx) {
        return reminderJob.send(requireTenant(ctx), LocalDate.now());
    }

    private static void apply(NotificationTemplate t, TemplateRequest r) {
        t.setEvent(r.getEvent());
        t.setLanguage(r.getLanguage());
        t.setBody(check(r.getEvent(), r.getBody().trim()));
    }

    /** Only the event's placeholders (and name, institution) may be used: anything else would reach the customer empty. */
    private static String check(NotificationEvent event, String body) {
        Set<String> unknown = new TreeSet<>(TemplateText.placeholders(body));
        unknown.removeAll(event.placeholders());
        unknown.removeAll(NotificationEvent.COMMON);
        if (!unknown.isEmpty()) {
            Set<String> allowed = new TreeSet<>(event.placeholders());
            allowed.addAll(NotificationEvent.COMMON);
            throw new AfriException("Unknown placeholders " + unknown + " for " + event + "; use " + allowed, ResponseEnum.VALIDATION_ERROR);
        }
        return body;
    }

    private static TemplateResponse response(NotificationTemplate t) {
        return new TemplateResponse(t.getId(), t.getEvent(), t.getLanguage(), t.getBody(), false, t.getStatus(), TemplateText.placeholders(t.getBody()),
                t.getCreatedBy(), t.getApprovedBy(), t.getApprovedAt());
    }

    private NotificationTemplate find(UUID id, AuthContext ctx) {
        return templateRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Template not found", ResponseEnum.NOT_FOUND));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Customer notifications belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    @Override
    public java.util.Map<String, Integer> promote(String message, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (message == null || message.isBlank() || message.length() > 300) {
            throw new AfriException("Give a message of up to 300 characters", ResponseEnum.VALIDATION_ERROR);
        }
        String campaign = UUID.randomUUID().toString().substring(0, 8);
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        org.springframework.data.domain.Page<UUID> page;
        int pageNo = 0;
        do {
            page = customerService.getOpenCustomerIds(tenantId, org.springframework.data.domain.PageRequest.of(pageNo++, 500));
            for (UUID customerId : page) {
                notifier.notify(tenantId, customerId, NotificationEvent.PROMOTION, "PROMO:" + campaign + ":" + customerId, java.util.Map.of("message", message.trim()))
                        .ifPresent(m -> counts.merge(m.getStatus() + (m.getReason() == null ? "" : " (" + m.getReason() + ")"), 1, Integer::sum));
            }
        } while (page.hasNext());
        return counts;
    }
}
