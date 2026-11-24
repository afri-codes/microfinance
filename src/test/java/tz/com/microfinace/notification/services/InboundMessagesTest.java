package tz.com.microfinace.notification.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.notification.entities.InboundMessage;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.entities.NotificationPreference;
import tz.com.microfinace.notification.repositories.InboundMessageRepository;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.notification.repositories.NotificationSettingsRepository;
import tz.com.microfinace.privacy.dto.ConsentDtos;
import tz.com.microfinace.privacy.services.ConsentLedger;
import tz.com.microfinace.privacy.services.ConsentService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InboundMessagesTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final Map<String, InboundMessage> inbound = new HashMap<>();
    private final NotificationPreference pref = new NotificationPreference();
    private final ConsentService consents = mock(ConsentService.class);
    private final ConsentLedger ledger = mock(ConsentLedger.class);
    private final Notifier notifier = mock(Notifier.class);
    private InboundMessages service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        InboundMessageRepository ir = mock(InboundMessageRepository.class);
        when(ir.save(any())).thenAnswer(i -> { InboundMessage m = i.getArgument(0); if (m.getId() == null) m.setId(UUID.randomUUID()); inbound.put(m.getProviderMessageId(), m); return m; });
        when(ir.findByTenantIdAndProviderMessageId(eq(tenantId), any())).thenAnswer(i -> Optional.ofNullable(inbound.get(i.getArgument(1))));
        NotificationPreferenceRepository pr = mock(NotificationPreferenceRepository.class);
        pref.setReminders(true);
        when(pr.findByTenantIdAndCustomerId(tenantId, customerId)).thenReturn(Optional.of(pref));
        when(pr.save(any())).thenAnswer(i -> i.getArgument(0));
        CustomerService customers = mock(CustomerService.class);
        when(customers.activeIdByPhone(tenantId, "+255754000111")).thenReturn(Optional.of(customerId));
        CustomerContactView contact = mock(CustomerContactView.class);
        when(contact.preferredLanguage()).thenReturn("en");
        when(customers.getContact(tenantId, customerId)).thenReturn(contact);
        TenantService tenants = mock(TenantService.class);
        when(tenants.activeIdByCode("upendo")).thenReturn(Optional.of(tenantId));
        IntegrationSecrets secrets = mock(IntegrationSecrets.class);
        when(secrets.read(eq(tenantId), eq("messaging"), anyString())).thenReturn(Map.of("inboundKey", "k-123"));
        service = new InboundMessages(ir, pr, mock(NotificationSettingsRepository.class), customers, tenants, secrets, ledger, consents, notifier);
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), eq(Object[].class))).thenAnswer(i -> {
            String jpql = i.getArgument(0);
            TypedQuery<Object[]> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getResultList()).thenReturn(jpql.contains("SavingsAccount") ? List.<Object[]>of(new Object[]{"SA-26111500123", "TZS", new BigDecimal("45000.00")})
                    : List.<Object[]>of(new Object[]{"LN-1", "TZS", LocalDate.of(2026, 12, 1)}));
            return q;
        });
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", em);
    }

    @Test
    void stopTurnsOffRemindersAndWithdrawsMarketingOnceEvenIfDeliveredTwice() {
        when(ledger.allows(tenantId, customerId, ConsentService.MARKETING)).thenReturn(true);
        InboundMessages.Inbound stop = new InboundMessages.Inbound("p-1", "+255754000111", " stop please", "SMS");
        InboundMessage m = service.receive("upendo", "k-123", stop);
        assertThat(m.getKeyword()).isEqualTo("STOP");
        assertThat(m.getStatus()).isEqualTo(InboundMessage.Status.HANDLED);
        assertThat(m.getSenderLastDigits()).isEqualTo("0111");
        assertThat(pref.isReminders()).isFalse();
        verify(consents).record(eq(customerId), argThat(r -> r.decision() == ConsentDtos.Decision.WITHDRAW), any());
        assertThat(service.receive("upendo", "k-123", stop).getId()).isEqualTo(m.getId());
        verify(consents, times(1)).record(any(), any(), any());
        verify(notifier).notify(eq(tenantId), eq(customerId), eq(NotificationEvent.PREFERENCE_CONFIRMED), anyString(), anyMap());
    }

    @Test
    void balAnswersWithBalancesFreeTextWaitsAndAWrongKeyIsRefused() {
        service.receive("upendo", "k-123", new InboundMessages.Inbound("p-2", "+255754000111", "SALIO", "WHATSAPP"));
        verify(notifier).notify(eq(tenantId), eq(customerId), eq(NotificationEvent.BALANCE_REPLY), anyString(),
                argThat(v -> v.get("balances").contains("savings ...0123 TZS 45000.00") && v.get("balances").contains("loan LN-1 next payment due 2026-12-01")));
        InboundMessage free = service.receive("upendo", "k-123", new InboundMessages.Inbound("p-3", "+255754000111", "Nataka kuongea na afisa", "SMS"));
        assertThat(free.getStatus()).isEqualTo(InboundMessage.Status.UNHANDLED);
        assertThat(service.receive("upendo", "k-123", new InboundMessages.Inbound("p-4", "+255700000000", "BAL", "SMS")).getStatus())
                .isEqualTo(InboundMessage.Status.UNKNOWN_SENDER);
        assertThatThrownBy(() -> service.receive("upendo", "wrong", new InboundMessages.Inbound("p-5", "+255754000111", "BAL", "SMS"))).hasMessageContaining("Not allowed");
    }
}
