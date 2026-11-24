package tz.com.microfinace.billing.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.billing.entities.SubscriptionInvoice;
import tz.com.microfinace.billing.entities.TenantBilling;
import tz.com.microfinace.billing.entities.UsageRecord;
import tz.com.microfinace.billing.repositories.SubscriptionInvoiceRepository;
import tz.com.microfinace.billing.repositories.TenantBillingRepository;
import tz.com.microfinace.billing.repositories.UsageRecordRepository;
import tz.com.microfinace.common.PlanAllowance.Resource;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BillingTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext finance = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN"), controller = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
    private final Map<UUID, TenantBilling> billings = new HashMap<>();
    private final Map<UUID, SubscriptionInvoice> invoices = new LinkedHashMap<>();
    private long clients = 4_999;
    private Billing billing;

    @BeforeEach
    void setUp() {
        TenantBillingRepository br = mock(TenantBillingRepository.class);
        when(br.save(any())).thenAnswer(i -> { TenantBilling b = i.getArgument(0); if (b.getId() == null) b.setId(UUID.randomUUID()); billings.put(b.getTenantId(), b); return b; });
        when(br.findByTenantId(any())).thenAnswer(i -> Optional.ofNullable(billings.get(i.getArgument(0))));
        UsageRecordRepository ur = mock(UsageRecordRepository.class);
        when(ur.findByTenantIdAndPeriod(any(), any())).thenReturn(Optional.empty());
        when(ur.save(any())).thenAnswer(i -> { UsageRecord u = i.getArgument(0); u.setId(UUID.randomUUID()); return u; });
        SubscriptionInvoiceRepository ir = mock(SubscriptionInvoiceRepository.class);
        when(ir.save(any())).thenAnswer(i -> { SubscriptionInvoice x = i.getArgument(0); if (x.getId() == null) x.setId(UUID.randomUUID()); invoices.put(x.getId(), x); return x; });
        when(ir.findById(any())).thenAnswer(i -> Optional.ofNullable(invoices.get(i.getArgument(0))));
        when(ir.findByTenantIdAndPeriod(any(), any())).thenAnswer(i -> invoices.values().stream().filter(x -> x.getPeriod().equals(i.getArgument(1))).findFirst());
        when(ir.findByTenantIdAndStatusIn(any(), any())).thenAnswer(i -> invoices.values().stream().filter(x -> ((Collection<?>) i.getArgument(1)).contains(x.getStatus())).toList());

        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(i -> query(i.getArgument(0)));
        billing = new Billing(br, ur, ir);
        org.springframework.test.util.ReflectionTestUtils.setField(billing, "entityManager", em);
    }

    @SuppressWarnings("unchecked")
    private TypedQuery<Object> query(String jpql) {
        TypedQuery<Object> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        Object result = jpql.startsWith("select p.code") ? new Object[]{"STARTER", "Starter", new BigDecimal("300000"), "TZS", 5_000, 10_000, 5, 25, 20_000, 5_120}
                : jpql.contains("from Customer") ? clients : 0L;
        when(q.getSingleResult()).thenAnswer(x -> result instanceof Long ? clients(jpql) : result);
        when(q.getResultList()).thenAnswer(x -> List.of(result));
        return q;
    }

    private Object clients(String jpql) {
        return jpql.contains("from Customer") ? clients : 0L;
    }

    @Test
    void thePlansLimitRefusesTheOneTooMany() {
        billing.requireRoom(tenantId, Resource.CLIENTS, 1);
        clients = 5_000;
        assertThatThrownBy(() -> billing.requireRoom(tenantId, Resource.CLIENTS, 1)).hasMessageContaining("allows 5000 clients and 5000 are in use");
        assertThat(billing.hasRoom(tenantId, Resource.CLIENTS, 1)).isFalse();
        assertThat(billing.hasRoom(tenantId, Resource.SMS_PER_MONTH, 1)).isTrue();
    }

    @Test
    void aTrialEndsReadOnlyUntilConvertedAndTrialMonthsAreNotInvoiced() {
        billing.on(new TenantLifecycleEvent(TenantLifecycleEvent.Type.ACTIVATED, tenantId, "JAMII", null, null, "ops@jamii.co.ke", List.of(), finance.userId()));
        LocalDate end = billings.get(tenantId).getTrialEndsOn();
        assertThat(end).isEqualTo(LocalDate.now().plusDays(30));
        assertThat(billing.computeStanding(tenantId, end).state()).isEqualTo(Billing.State.TRIAL);
        assertThat(billing.computeStanding(tenantId, end.plusDays(1)).state()).isEqualTo(Billing.State.READ_ONLY);
        assertThat(billing.close(tenantId, YearMonth.now().minusMonths(1).toString(), null)).isEmpty();

        assertThatThrownBy(() -> billing.convert(tenantId, new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"))).hasMessageContaining("platform staff");
        billing.convert(tenantId, finance);
        assertThat(billing.computeStanding(tenantId, end.plusDays(1)).state()).isEqualTo(Billing.State.ACTIVE);
        assertThat(billing.close(tenantId, YearMonth.now().minusMonths(1).toString(), null)).as("months before signing up are free").isEmpty();
    }

    @Test
    void anUnpaidInvoiceGivesGraceThenReadOnlyAndPaymentRestoresIt() {
        SubscriptionInvoice i = billing.close(tenantId, YearMonth.now().minusMonths(1).toString(), null).orElseThrow(); // onboarded before billing: subscribed
        assertThat(i.getAmount()).isEqualByComparingTo("300000");
        assertThat(billing.close(tenantId, i.getPeriod(), null)).as("one invoice a month").isEmpty();
        LocalDate due = i.getDueOn();
        assertThat(billing.computeStanding(tenantId, due).state()).isEqualTo(Billing.State.ACTIVE);
        assertThat(billing.computeStanding(tenantId, due.plusDays(1)).state()).isEqualTo(Billing.State.GRACE);
        assertThat(billing.computeStanding(tenantId, due.plusDays(15)).state()).isEqualTo(Billing.State.READ_ONLY);

        billing.requestVoid(i.getId(), "duplicate", finance);
        assertThatThrownBy(() -> billing.decideVoid(i.getId(), true, finance)).hasMessageContaining("cannot approve a change you made");
        billing.decideVoid(i.getId(), false, controller);
        billing.recordPayment(i.getId(), new Billing.Payment(LocalDate.now(), "NMB-77812"), finance);
        assertThat(billing.computeStanding(tenantId, due.plusDays(15)).state()).isEqualTo(Billing.State.ACTIVE);
    }
}
