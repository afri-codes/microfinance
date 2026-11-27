package tz.com.microfinace.payments.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.payments.dto.PaymentResultEvent;
import tz.com.microfinace.payments.dto.RemotePayoutEnvelope;
import tz.com.microfinace.payments.entities.MobilePayout;
import tz.com.microfinace.payments.repositories.MobilePayoutRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MobilePayoutsTest {
    MobilePayoutRepository repository = mock(MobilePayoutRepository.class);
    PaymentServiceClient client = mock(PaymentServiceClient.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    Map<UUID, MobilePayout> rows = new HashMap<>();
    MobilePayouts payouts;
    UUID tenant = UUID.randomUUID(), maker = UUID.randomUUID(), checker = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenAnswer(i -> { MobilePayout p = i.getArgument(0); if (p.getId() == null) p.setId(UUID.randomUUID()); rows.put(p.getId(), p); return p; });
        when(repository.findById(any())).thenAnswer(i -> Optional.ofNullable(rows.get((UUID) i.getArgument(0))));
        when(repository.findByIdAndTenantId(any(), any())).thenAnswer(i -> Optional.ofNullable(rows.get((UUID) i.getArgument(0))));
        when(repository.findByReference(anyString())).thenAnswer(i -> rows.values().stream().filter(p -> p.getReference().equals(i.getArgument(0))).findFirst());
        payouts = new MobilePayouts(repository, client, events, true, "CLICKPESA", "MICROFINANCE", 3);
    }

    private MobilePayout requested(MobilePayout.Kind kind) {
        return payouts.request(new MobilePayouts.Request(tenant, kind, UUID.randomUUID(), "LN-1", new BigDecimal("50000"), "TZS", "0712345678", "Asha",
                null, maker));
    }

    @Test
    void anUnreachablePaymentServiceIsRetriedWithBackoffThenDeadLettered() {
        MobilePayout p = requested(MobilePayout.Kind.LOAN_DISBURSEMENT);
        when(client.payout(any(), any())).thenThrow(new RuntimeException("connection refused"));
        payouts.send(p.getId());
        assertThat(p.getStatus()).isEqualTo(MobilePayout.Status.REQUESTED);
        assertThat(p.getNextAttemptAt()).isAfter(LocalDateTime.now().plusSeconds(50));
        payouts.send(p.getId());
        payouts.send(p.getId());
        assertThat(p.getStatus()).isEqualTo(MobilePayout.Status.DEAD_LETTER);
        verifyNoInteractions(events);

        // never confirmed sent: a retry keeps the reference, which payment-service treats as the same payout
        String reference = p.getReference();
        payouts.decide(p.getId(), new MobilePayouts.Decision("RETRY", "payment-service back up", null), new AuthContext(checker, tenant, null, "STAFF"));
        assertThat(p.getReference()).isEqualTo(reference);
        assertThat(p.getStatus()).isEqualTo(MobilePayout.Status.REQUESTED);
    }

    @Test
    void aPaidResultSettlesOnceAndAFailedDisbursementWaitsForADecision() {
        MobilePayout paid = requested(MobilePayout.Kind.LOAN_DISBURSEMENT);
        RemotePayoutEnvelope accepted = new RemotePayoutEnvelope();
        accepted.setData(new RemotePayoutEnvelope.Data());
        accepted.getData().setStatus("PENDING");
        when(client.payout(any(), any())).thenReturn(accepted);
        payouts.send(paid.getId());
        assertThat(paid.getStatus()).isEqualTo(MobilePayout.Status.SENT);
        payouts.apply(result(paid.getReference(), "SUCCESS"));
        payouts.apply(result(paid.getReference(), "SUCCESS")); // redelivered
        verify(events, times(1)).publishEvent(argThat((Object e) -> e instanceof MobilePayoutSettled s && s.paid()));

        MobilePayout failed = requested(MobilePayout.Kind.LOAN_DISBURSEMENT);
        payouts.send(failed.getId());
        payouts.apply(result(failed.getReference(), "FAILED"));
        assertThat(failed.getStatus()).isEqualTo(MobilePayout.Status.DEAD_LETTER);
        assertThatThrownBy(() -> payouts.decide(failed.getId(), new MobilePayouts.Decision("RETRY", "x", null), new AuthContext(maker, tenant, null, "STAFF")))
                .hasMessageContaining("does not decide");
        assertThatThrownBy(() -> payouts.decide(failed.getId(), new MobilePayouts.Decision("CANCEL", "x", null), new AuthContext(checker, tenant, null, "STAFF")))
                .hasMessageContaining("cannot be cancelled");
        String old = failed.getReference();
        payouts.decide(failed.getId(), new MobilePayouts.Decision("RETRY", "wrong wallet fixed", null), new AuthContext(checker, tenant, null, "STAFF"));
        assertThat(failed.getReference()).as("refused at the provider: a new payout").isNotEqualTo(old);
    }

    @Test
    void aFailedWithdrawalPayoutReleasesTheMoneyAtOnce() {
        MobilePayout p = requested(MobilePayout.Kind.SAVINGS_WITHDRAWAL);
        RemotePayoutEnvelope accepted = new RemotePayoutEnvelope();
        accepted.setData(new RemotePayoutEnvelope.Data());
        accepted.getData().setStatus("PENDING");
        when(client.payout(any(), any())).thenReturn(accepted);
        payouts.send(p.getId());
        payouts.apply(result(p.getReference(), "FAILED"));
        assertThat(p.getStatus()).isEqualTo(MobilePayout.Status.FAILED);
        verify(events).publishEvent(argThat((Object e) -> e instanceof MobilePayoutSettled s && !s.paid() && s.kind() == MobilePayout.Kind.SAVINGS_WITHDRAWAL));
    }

    private static PaymentResultEvent result(String reference, String status) {
        PaymentResultEvent e = new PaymentResultEvent();
        e.setReference(reference);
        e.setStatus(status);
        e.setMethod("PAYOUT");
        return e;
    }
}
