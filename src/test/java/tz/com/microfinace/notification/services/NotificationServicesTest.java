package tz.com.microfinace.notification.services;

import afriUtils.dto.SmsBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.notification.dto.PreferenceDto;
import tz.com.microfinace.notification.dto.TemplateRequest;
import tz.com.microfinace.notification.entities.*;
import tz.com.microfinace.notification.repositories.NotificationMessageRepository;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.notification.repositories.NotificationTemplateRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationServicesTest {
    private final UUID tenantId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    private final Map<String, NotificationMessage> messages = new LinkedHashMap<>();
    private final Map<UUID, NotificationTemplate> templates = new LinkedHashMap<>();
    private final Map<UUID, NotificationPreference> preferences = new HashMap<>();
    private String language = "sw";
    private boolean marketingConsent;

    private final NotificationMessageRepository messageRepository = mock(NotificationMessageRepository.class);
    private final NotificationTemplateRepository templateRepository = mock(NotificationTemplateRepository.class);
    private final NotificationPreferenceRepository preferenceRepository = mock(NotificationPreferenceRepository.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private final TenantService tenantService = mock(TenantService.class);
    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final LoanPortfolio loanPortfolio = mock(LoanPortfolio.class);
    private Notifier notifier;
    private NotificationServiceImpl service;
    private ReminderJob reminders;

    @BeforeEach
    void setUp() {
        notifier = new Notifier(messageRepository, templateRepository, preferenceRepository, customerService, tenantService, rabbitTemplate,
                (tenant, customer, purpose) -> marketingConsent);
        ReflectionTestUtils.setField(notifier, "smsOutQueue", "smsout_queue");
        ReflectionTestUtils.setField(notifier, "smsClientId", "client");
        ReflectionTestUtils.setField(notifier, "smsClientSecret", "secret");
        reminders = new ReminderJob(loanPortfolio, notifier);
        service = new NotificationServiceImpl(templateRepository, preferenceRepository, messageRepository, customerService, reminders, notifier);
        when(customerService.getContact(eq(tenantId), any())).thenAnswer(inv -> new CustomerContactView(customerId, "CU-1", "Asha Juma", "Asha",
                "+255754111222", null, language, CustomerStatus.ACTIVE));
        TenantResponse tenant = new TenantResponse();
        tenant.setLegalName("Ziwa SACCOS");
        when(tenantService.getTenant(tenantId)).thenReturn(tenant);
        when(messageRepository.existsByTenantIdAndEventKey(eq(tenantId), any())).thenAnswer(inv -> messages.containsKey(inv.<String>getArgument(1)));
        when(messageRepository.save(any())).thenAnswer(inv -> {
            NotificationMessage m = inv.getArgument(0);
            messages.put(m.getEventKey(), m);
            return m;
        });
        when(templateRepository.save(any())).thenAnswer(inv -> {
            NotificationTemplate t = inv.getArgument(0);
            if (t.getId() == null) t.setId(UUID.randomUUID());
            templates.put(t.getId(), t);
            return t;
        });
        when(templateRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(templates.get(inv.getArgument(0))));
        when(templateRepository.findByTenantIdAndEventAndLanguageAndStatus(eq(tenantId), any(), any(), any())).thenAnswer(inv -> templates.values().stream()
                .filter(t -> t.getEvent() == inv.getArgument(1) && t.getLanguage().equals(inv.getArgument(2)) && t.getStatus() == inv.getArgument(3)).toList());
        when(preferenceRepository.findByTenantIdAndCustomerId(eq(tenantId), any())).thenAnswer(inv -> Optional.ofNullable(preferences.get(inv.getArgument(1))));
        when(preferenceRepository.save(any())).thenAnswer(inv -> {
            NotificationPreference p = inv.getArgument(0);
            preferences.put(p.getCustomerId(), p);
            return p;
        });
    }

    @Test
    void sendsOnceInTheCustomersLanguageWithTheBuiltInWording() {
        Map<String, String> values = Map.of("amount", "250,000", "currency", "TZS", "accountNo", "SA-1", "balance", "1,247,640");

        NotificationMessage m = notifier.notify(tenantId, customerId, NotificationEvent.SAVINGS_DEPOSITED, "DEP:1", values).orElseThrow();
        Optional<NotificationMessage> again = notifier.notify(tenantId, customerId, NotificationEvent.SAVINGS_DEPOSITED, "DEP:1", values);

        assertThat(again).isEmpty();
        assertThat(m.getStatus()).isEqualTo(MessageStatus.QUEUED);
        assertThat(m.getBody()).isEqualTo("Ndugu Asha, TZS 250,000 zimewekwa kwenye akaunti SA-1. Salio TZS 1,247,640. Ziwa SACCOS");
        ArgumentCaptor<Object> sms = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate, times(1)).convertAndSend(eq("smsout_queue"), sms.capture());
        assertThat(((SmsBody) sms.getValue()).getSenderMobileNumber()).containsExactly("255754111222");
    }

    @Test
    void remindersRespectTheOptOutButReceiptsStillGoOut() {
        service.updatePreference(customerId, new PreferenceDto(false, "en"), maker);

        NotificationMessage reminder = notifier.notify(tenantId, customerId, NotificationEvent.REPAYMENT_DUE, "DUE:1", Map.of()).orElseThrow();
        NotificationMessage receipt = notifier.notify(tenantId, customerId, NotificationEvent.REPAYMENT_POSTED, "PAY:1",
                Map.of("amount", "94,559.60", "currency", "TZS", "loanNo", "LN-1", "outstanding", "905,440.40")).orElseThrow();

        assertThat(reminder.getStatus()).isEqualTo(MessageStatus.SKIPPED);
        assertThat(reminder.getReason()).contains("opted out");
        assertThat(receipt.getStatus()).isEqualTo(MessageStatus.QUEUED);
        assertThat(receipt.getLanguage()).isEqualTo("en"); // the preference overrides the customer record
    }

    @Test
    void withoutSmsSettingsMessagesAreRecordedAsSkipped() {
        ReflectionTestUtils.setField(notifier, "smsClientId", "");

        NotificationMessage m = notifier.notify(tenantId, customerId, NotificationEvent.LOAN_CLOSED, "CLOSED:1", Map.of("loanNo", "LN-1")).orElseThrow();

        assertThat(m.getStatus()).isEqualTo(MessageStatus.SKIPPED);
        assertThat(m.getReason()).contains("NOTIFICATION_SMS_CLIENT_ID");
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void anInstitutionsTemplateIsCheckedApprovedBySomeoneElseAndThenUsed() {
        assertThatThrownBy(() -> service.createTemplate(new TemplateRequest(NotificationEvent.LOAN_CLOSED, "sw", "Hongera {{name}}, {{balance}}"), maker))
                .hasMessageContaining("Unknown placeholders [balance]");
        var draft = service.createTemplate(new TemplateRequest(NotificationEvent.LOAN_CLOSED, "sw", "Hongera {{name}}! Mkopo {{loanNo}} umekamilika."), maker);
        assertThatThrownBy(() -> service.activateTemplate(draft.getId(), maker)).hasMessage("You cannot approve a change you made");
        service.activateTemplate(draft.getId(), checker);

        NotificationMessage m = notifier.notify(tenantId, customerId, NotificationEvent.LOAN_CLOSED, "CLOSED:2", Map.of("loanNo", "LN-9")).orElseThrow();

        assertThat(m.getBody()).isEqualTo("Hongera Asha! Mkopo LN-9 umekamilika.");
        assertThat(m.getTemplateId()).isEqualTo(draft.getId());
        assertThat(service.preview(NotificationEvent.LOAN_OVERDUE, null, maker).getParts()).isEqualTo(1);
    }

    @Test
    void remindersGoOutThreeAndOneDayBeforeAndAtThreeDaysOverdueOnce() {
        LocalDate today = LocalDate.now();
        when(loanPortfolio.unpaidDueOn(eq(tenantId), any())).thenAnswer(inv -> {
            LocalDate d = inv.getArgument(1);
            return d.equals(today.plusDays(3)) || d.equals(today.minusDays(3))
                    ? List.of(new LoanPortfolio.DueInstalment(UUID.randomUUID(), "LN-" + d, customerId, "TZS", d, new BigDecimal("94559.60")))
                    : List.of();
        });

        assertThat(reminders.send(tenantId, today)).isEqualTo(2);

        assertThat(messages.values()).extracting(NotificationMessage::getEvent)
                .containsExactlyInAnyOrder(NotificationEvent.REPAYMENT_DUE, NotificationEvent.LOAN_OVERDUE);
        assertThat(messages.values()).anySatisfy(m -> assertThat(m.getBody()).contains("imechelewa siku 3"));
    }

    @Test
    void marketingNeedsConsentButRemindersStillGoOut() {
        NotificationMessage promo = notifier.notify(tenantId, customerId, NotificationEvent.PROMOTION, "PROMO:1", Map.of("message", "New savings product!"))
                .orElseThrow();
        assertThat(promo.getStatus()).isEqualTo(MessageStatus.SKIPPED);
        assertThat(promo.getReason()).isEqualTo("no marketing consent");
        NotificationMessage reminder = notifier.notify(tenantId, customerId, NotificationEvent.REPAYMENT_DUE, "DUE:9",
                Map.of("loanNo", "LN-1", "dueDate", "2026-12-01", "amountDue", "50,000", "currency", "TZS")).orElseThrow();
        assertThat(reminder.getStatus()).isEqualTo(MessageStatus.QUEUED);

        marketingConsent = true;
        assertThat(notifier.notify(tenantId, customerId, NotificationEvent.PROMOTION, "PROMO:2", Map.of("message", "New savings product!"))
                .orElseThrow().getStatus()).isEqualTo(MessageStatus.QUEUED);
    }
}
