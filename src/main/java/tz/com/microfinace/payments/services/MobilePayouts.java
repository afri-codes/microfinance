package tz.com.microfinace.payments.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.keySecrets.services.FieldCrypto;
import tz.com.microfinace.payments.dto.PaymentResultEvent;
import tz.com.microfinace.payments.dto.RemotePayoutEnvelope;
import tz.com.microfinace.payments.dto.RemotePayoutRequest;
import tz.com.microfinace.payments.entities.MobilePayout;
import tz.com.microfinace.payments.repositories.MobilePayoutRepository;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Mobile-money payouts (B2C) through payment-service (BP-14, BP-22, BP-35 outbound). The payout is recorded in the
 * caller's transaction and sent once it commits, with an idempotency reference; sending is retried with backoff when
 * payment-service cannot be reached, and after {@code payment.service.payouts.max-attempts} the payout goes to the
 * dead-letter list. The provider's final answer arrives on the result topic (method PAYOUT): paid, the caller books it
 * out of transit; failed, a withdrawal is released, while a disbursement (already booked out) waits in the dead-letter
 * list for a person to send it again or record that it was paid another way.
 */
@Slf4j
@Service
public class MobilePayouts {
    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String FIELD = "payout.phone";

    private final MobilePayoutRepository repository;
    private final PaymentServiceClient client;
    private final ApplicationEventPublisher events;
    private final boolean enabled;
    private final String provider;
    private final String system;
    private final int maxAttempts;

    public MobilePayouts(MobilePayoutRepository repository, PaymentServiceClient client, ApplicationEventPublisher events,
                         @Value("${payment.service.payouts.enabled:false}") boolean enabled,
                         @Value("${payment.service.payouts.provider:CLICKPESA}") String provider,
                         @Value("${payment.service.system:MICROFINANCE}") String system,
                         @Value("${payment.service.payouts.max-attempts:8}") int maxAttempts) {
        this.repository = repository;
        this.client = client;
        this.events = events;
        this.enabled = enabled;
        this.provider = provider;
        this.system = system;
        this.maxAttempts = maxAttempts;
    }

    /** True when mobile-money payouts are sent by the system (otherwise staff pay out and type the provider's reference). */
    public boolean enabled() {
        return enabled;
    }

    public record Request(UUID tenantId, MobilePayout.Kind kind, UUID targetId, String targetNo, BigDecimal amount, String currency, String phone,
                          String recipientName, UUID branchId, UUID actorId) {
    }

    public record Decision(String action, String note, String paidFromAccount) {
    }

    /** Records the payout in the caller's transaction; it is sent once that transaction commits. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MobilePayout request(Request r) {
        if (!enabled) throw new AfriException("Mobile-money payouts are not switched on", ResponseEnum.VALIDATION_ERROR);
        if (r.phone() == null || r.phone().isBlank()) throw new AfriException("The customer has no phone number for mobile money", ResponseEnum.VALIDATION_ERROR);
        MobilePayout p = new MobilePayout();
        p.setTenantId(r.tenantId());
        p.setKind(r.kind());
        p.setTargetId(r.targetId());
        p.setTargetNo(r.targetNo());
        p.setReference(newReference());
        p.setAmount(r.amount());
        p.setCurrency(r.currency());
        p.setPhone(FieldCrypto.get() == null ? r.phone() : FieldCrypto.get().encrypt(r.tenantId(), FIELD, r.phone()));
        p.setRecipientName(r.recipientName());
        p.setBranchId(r.branchId());
        p.setNextAttemptAt(LocalDateTime.now());
        p.setCreatedBy(r.actorId());
        MobilePayout saved = repository.save(p);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        send(saved.getId());
                    } catch (RuntimeException e) {
                        log.warn("Payout {} not sent at once ({}); the retry job will send it", saved.getReference(), e.getMessage());
                    }
                }
            });
        }
        log.info("MOBILE_PAYOUT {} {} {} {} for {}", saved.getReference(), r.kind(), r.amount(), r.currency(), r.targetNo());
        return saved;
    }

    /**
     * Sends one REQUESTED payout; a failure to reach payment-service schedules the next try (1, 2, 4 ... 60 minutes).
     * Runs outside any transaction (after the caller's commit, or from the retry job): the remote call is not held inside one.
     */
    public void send(UUID payoutId) {
        MobilePayout p = repository.findById(payoutId).orElseThrow();
        if (p.getStatus() != MobilePayout.Status.REQUESTED) return;
        p.setAttempts(p.getAttempts() + 1);
        try {
            String phone = FieldCrypto.get() == null ? p.getPhone() : FieldCrypto.get().decrypt(p.getTenantId(), FIELD, p.getPhone());
            RemotePayoutEnvelope answer = client.payout(provider, new RemotePayoutRequest(system, p.getReference(), p.getAmount(), p.getCurrency(), phone,
                    p.getRecipientName(), p.getKind() + " " + (p.getTargetNo() == null ? "" : p.getTargetNo())));
            String status = answer == null || answer.getData() == null ? null : answer.getData().getStatus();
            p.setStatus(MobilePayout.Status.SENT);
            p.setLastError(null);
            if (answer != null && answer.getData() != null) p.setProviderReference(answer.getData().getProviderReference());
            if ("SUCCESS".equals(status) || "FAILED".equals(status)) finish(p, "SUCCESS".equals(status), answer.getData().getProviderMessage());
        } catch (RuntimeException e) {
            p.setLastError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(500, e.getMessage().length())));
            if (p.getAttempts() >= maxAttempts) {
                p.setStatus(MobilePayout.Status.DEAD_LETTER);
                log.error("MOBILE_PAYOUT_DEAD_LETTER {}: payment-service not reached after {} attempts: {}", p.getReference(), p.getAttempts(), p.getLastError());
            } else {
                p.setNextAttemptAt(LocalDateTime.now().plusMinutes(Math.min(60, 1L << (p.getAttempts() - 1))));
            }
        }
        repository.save(p);
    }

    @Scheduled(fixedDelayString = "${payment.service.payouts.retry-ms:60000}")
    @SchedulerLock(name = "mobilePayoutRetry", lockAtMostFor = "PT10M")
    public void retryDue() {
        if (!enabled) return;
        for (MobilePayout p : repository.findTop100ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAt(MobilePayout.Status.REQUESTED, LocalDateTime.now())) {
            try {
                send(p.getId());
            } catch (RuntimeException e) {
                log.warn("Payout {} retry failed: {}", p.getReference(), e.getMessage());
            }
        }
    }

    /** The provider's final answer (result topic, method PAYOUT); a payout already ended is left alone. */
    @Transactional
    public void apply(PaymentResultEvent e) {
        MobilePayout p = repository.findByReference(e.getReference()).orElse(null);
        if (p == null) {
            log.warn("Payout result for unknown reference {}", e.getReference());
            return;
        }
        if (p.getStatus() != MobilePayout.Status.SENT && p.getStatus() != MobilePayout.Status.REQUESTED) return;
        if (e.getProviderReference() != null) p.setProviderReference(e.getProviderReference());
        finish(p, "SUCCESS".equals(e.getStatus()), e.getFailureReason() != null ? e.getFailureReason() : e.getMessage());
        repository.save(p);
    }

    private void finish(MobilePayout p, boolean paid, String message) {
        p.setCompletedAt(LocalDateTime.now());
        if (paid) {
            p.setStatus(MobilePayout.Status.SUCCESS);
            events.publishEvent(new MobilePayoutSettled(p.getId(), p.getKind(), p.getTenantId(), p.getTargetId(), true, p.getAmount(), p.getCurrency(),
                    p.getProviderReference() != null ? p.getProviderReference() : p.getReference(), null, p.getBranchId(), p.getCreatedBy()));
            return;
        }
        p.setLastError(message);
        if (p.getKind() != MobilePayout.Kind.LOAN_DISBURSEMENT) { // nothing was booked out yet: release (withdrawal) or keep in suspense (refund)
            p.setStatus(MobilePayout.Status.FAILED);
            events.publishEvent(new MobilePayoutSettled(p.getId(), p.getKind(), p.getTenantId(), p.getTargetId(), false, p.getAmount(), p.getCurrency(),
                    p.getReference(), null, p.getBranchId(), p.getCreatedBy()));
        } else { // the disbursement is booked; the money waits in transit for a decision
            p.setStatus(MobilePayout.Status.DEAD_LETTER);
            log.error("MOBILE_PAYOUT_FAILED {} for {}: {}", p.getReference(), p.getTargetNo(), message);
        }
    }

    // ---------------------------------------------------------------- dead letters: a person decides

    @Transactional(readOnly = true)
    public List<MobilePayout> open(AuthContext ctx) {
        return repository.findByTenantIdAndStatusInOrderByCreatedAtDesc(tenant(ctx),
                EnumSet.of(MobilePayout.Status.REQUESTED, MobilePayout.Status.SENT, MobilePayout.Status.DEAD_LETTER));
    }

    /**
     * RETRY sends it again (under a new reference only when the provider refused the old one); PAID_ELSEWHERE records that
     * the money left another way, naming the ledger account it left from (bank or cash); CANCEL ends a withdrawal payout
     * and releases the customer's money (a disbursement cannot be cancelled here: reverse the disbursement instead).
     */
    @Transactional
    public MobilePayout decide(UUID payoutId, Decision d, AuthContext ctx) {
        MobilePayout p = repository.findByIdAndTenantId(payoutId, tenant(ctx)).orElseThrow(() -> new AfriException("Payout not found", ResponseEnum.NOT_FOUND));
        if (p.getStatus() != MobilePayout.Status.DEAD_LETTER) throw new AfriException("Only a payout in the dead-letter list is decided; this one is " + p.getStatus(),
                ResponseEnum.VALIDATION_ERROR);
        if (d == null || d.action() == null || d.note() == null || d.note().isBlank()) throw new AfriException("Give the decision and why", ResponseEnum.VALIDATION_ERROR);
        if (ctx.userId().equals(p.getCreatedBy())) throw new AfriException("The person who started the payout does not decide it", ResponseEnum.FORBIDDEN);
        p.setDecidedBy(ctx.userId());
        p.setDecisionNote(d.note().trim());
        switch (d.action()) {
            case "RETRY" -> {
                // the provider refused the old reference for good: a new payout. Never confirmed sent: the same reference,
                // which payment-service answers with the existing payout if it did arrive, so nothing is paid twice
                if (p.getCompletedAt() != null) p.setReference(newReference());
                p.setCompletedAt(null);
                p.setStatus(MobilePayout.Status.REQUESTED);
                p.setAttempts(0);
                p.setNextAttemptAt(LocalDateTime.now());
            }
            case "PAID_ELSEWHERE" -> {
                if (d.paidFromAccount() == null || d.paidFromAccount().isBlank()) throw new AfriException("Name the account the money left from", ResponseEnum.VALIDATION_ERROR);
                p.setStatus(MobilePayout.Status.SETTLED_MANUALLY);
                p.setManualAccountCode(d.paidFromAccount().trim());
                p.setCompletedAt(LocalDateTime.now());
                events.publishEvent(new MobilePayoutSettled(p.getId(), p.getKind(), p.getTenantId(), p.getTargetId(), true, p.getAmount(), p.getCurrency(),
                        p.getReference(), p.getManualAccountCode(), p.getBranchId(), ctx.userId()));
            }
            case "CANCEL" -> {
                if (p.getKind() == MobilePayout.Kind.LOAN_DISBURSEMENT) {
                    throw new AfriException("A disbursement already booked cannot be cancelled here: send it again, record it paid, or reverse the disbursement",
                            ResponseEnum.VALIDATION_ERROR);
                }
                p.setStatus(MobilePayout.Status.CANCELLED);
                events.publishEvent(new MobilePayoutSettled(p.getId(), p.getKind(), p.getTenantId(), p.getTargetId(), false, p.getAmount(), p.getCurrency(),
                        p.getReference(), null, p.getBranchId(), ctx.userId()));
            }
            default -> throw new AfriException("Decide RETRY, PAID_ELSEWHERE or CANCEL", ResponseEnum.VALIDATION_ERROR);
        }
        log.info("MOBILE_PAYOUT {} decided {} by {}: {}", p.getReference(), d.action(), ctx.userId(), d.note());
        return repository.save(p);
    }

    private static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Payouts belong to an institution", ResponseEnum.VALIDATION_ERROR);
        return ctx.tenantId();
    }

    private static String newReference() {
        StringBuilder b = new StringBuilder("MP");
        for (int i = 0; i < 16; i++) b.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        return b.toString();
    }
}
