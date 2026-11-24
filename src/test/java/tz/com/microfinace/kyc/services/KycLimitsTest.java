package tz.com.microfinace.kyc.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.KycTierLimit;
import tz.com.microfinace.kyc.repositories.KycTierLimitRepository;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KycLimitsTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext admin = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<String, KycTierLimit> limits = new HashMap<>();
    private final KycService kyc = mock(KycService.class);
    private BigDecimal balance = new BigDecimal("900000"), monthCredits = new BigDecimal("400000"), todayDebits = new BigDecimal("150000");
    private KycLimits service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        KycTierLimitRepository r = mock(KycTierLimitRepository.class);
        when(r.save(any())).thenAnswer(i -> { KycTierLimit l = i.getArgument(0); limits.put(l.getTier() + l.getCurrency(), l); return l; });
        when(r.findByTenantIdAndTierAndCurrency(eq(tenantId), any(), any())).thenAnswer(i -> Optional.ofNullable(limits.get(i.getArgument(1).toString() + i.getArgument(2))));
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), eq(BigDecimal.class))).thenAnswer(i -> {
            String jpql = i.getArgument(0);
            TypedQuery<BigDecimal> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getSingleResult()).thenAnswer(x -> jpql.contains("ledgerBalance") ? balance : jpql.contains("DEPOSIT") ? monthCredits : todayDebits);
            return q;
        });
        service = new KycLimits(r, kyc);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", em);
        service.save(new KycLimits.LimitRequest(KycTier.BASIC, "TZS", new BigDecimal("1000000"), new BigDecimal("500000"), new BigDecimal("200000")), admin);
    }

    @Test
    void aBasicCustomerIsHeldToTheBalanceMonthlyAndDailyCaps() {
        when(kyc.approvedTier(tenantId, customerId)).thenReturn(Optional.empty()); // no approved tier: BASIC
        assertThat(service.creditRefusal(tenantId, customerId, "TZS", new BigDecimal("100000"))).isEmpty();
        assertThat(service.creditRefusal(tenantId, customerId, "TZS", new BigDecimal("100001"))).get().asString().contains("limit for BASIC");
        balance = BigDecimal.ZERO;
        assertThat(service.creditRefusal(tenantId, customerId, "TZS", new BigDecimal("100001"))).get().asString().contains("Deposits this month");
        assertThat(service.debitRefusal(tenantId, customerId, "TZS", new BigDecimal("50000"))).isEmpty();
        assertThat(service.debitRefusal(tenantId, customerId, "TZS", new BigDecimal("50001"))).get().asString().contains("daily limit");
        assertThat(service.creditRefusal(tenantId, customerId, "USD", new BigDecimal("99999999"))).as("no limits in USD").isEmpty();
    }

    @Test
    void aDeeperTierIsNeverTighterAndHasItsOwnRoom() {
        assertThatThrownBy(() -> service.save(new KycLimits.LimitRequest(KycTier.STANDARD, "TZS", new BigDecimal("900000"), null, null), admin))
                .hasMessageContaining("STANDARD cannot allow less than BASIC");
        service.save(new KycLimits.LimitRequest(KycTier.STANDARD, "TZS", new BigDecimal("5000000"), null, null), admin);
        when(kyc.approvedTier(tenantId, customerId)).thenReturn(Optional.of(KycTier.STANDARD));
        assertThat(service.creditRefusal(tenantId, customerId, "TZS", new BigDecimal("3000000"))).isEmpty();
        assertThat(KycLimits.tighter(null, new BigDecimal("1"), true)).isFalse();
    }
}
