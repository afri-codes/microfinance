package tz.com.microfinace.payments.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.payments.dto.*;
import tz.com.microfinace.payments.entities.*;
import tz.com.microfinace.payments.repositories.PaymentCollectionRepository;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Customer payments collected through payment-service (BP-35 inbound). payment-service talks to ClickPesa/Selcom,
 * handles their webhooks and reconciliation, and reports each final result; this service starts collections and
 * applies the results to loans and savings. Methods are not transactional: a refused posting must not undo the
 * record of a payment that was made, which then goes to suspense.
 */
@Service
@Slf4j
public class CollectionService {
    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PaymentCollectionRepository collectionRepository;
    private final PaymentServiceClient client;
    private final PaymentRouter router;
    private final LoanPortfolio loanPortfolio;
    private final SavingsDirectory savingsDirectory;
    private final CustomerService customerService;
    private final JsonMapper jsonMapper;
    private final String system;
    private final String clearingAccount;
    private final String suspenseAccount;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MobilePayouts mobilePayouts;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.transaction.support.TransactionTemplate transactions;
    @Value("${payment.service.suspense.refund-after-days:7}")
    private int refundAfterDays = 7;

    public CollectionService(PaymentCollectionRepository collectionRepository, PaymentServiceClient client, PaymentRouter router,
                             LoanPortfolio loanPortfolio, SavingsDirectory savingsDirectory, CustomerService customerService, JsonMapper jsonMapper,
                             @Value("${payment.service.system:MICROFINANCE}") String system,
                             @Value("${payment.service.clearing-account:1140}") String clearingAccount,
                             @Value("${payment.service.suspense-account:2410}") String suspenseAccount) {
        this.collectionRepository = collectionRepository;
        this.client = client;
        this.router = router;
        this.loanPortfolio = loanPortfolio;
        this.savingsDirectory = savingsDirectory;
        this.customerService = customerService;
        this.jsonMapper = jsonMapper;
        this.system = system;
        this.clearingAccount = clearingAccount;
        this.suspenseAccount = suspenseAccount;
    }

    // ---------------------------------------------------------------- start, refresh, retry

    public CollectionResponse start(CollectionRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        PaymentRouter.Target target = router.resolve(tenantId, r.getReference())
                .orElseThrow(() -> new AfriException("No loan or savings account matches " + r.getReference(), ResponseEnum.VALIDATION_ERROR));
        PaymentCollection c = new PaymentCollection();
        c.setTenantId(tenantId);
        c.setTargetType(target.type());
        c.setTargetId(target.id());
        if (target.type() == TargetType.LOAN) {
            LoanPortfolio.LoanSummary loan = loanPortfolio.summary(tenantId, target.id()).orElseThrow();
            if (r.getAmount().compareTo(loan.outstanding()) > 0) {
                throw new AfriException("Loan " + loan.loanNo() + " has a balance of " + loan.outstanding().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            }
            c.setPurpose(CollectionPurpose.LOAN_REPAYMENT);
            c.setTargetRef(loan.loanNo());
            c.setCustomerId(loan.customerId());
            c.setCurrency(loan.currency());
        } else {
            SavingsDirectory.AccountBalance account = savingsDirectory.balance(tenantId, target.id()).orElseThrow();
            c.setPurpose(CollectionPurpose.SAVINGS_DEPOSIT);
            c.setTargetRef(r.getReference().trim().toUpperCase(Locale.ROOT));
            c.setCustomerId(savingsDirectory.customerOf(tenantId, target.id()));
            c.setCurrency(account.currency());
        }
        CustomerContactView customer = customerService.getContact(tenantId, c.getCustomerId());
        c.setPhone(r.getPhone() != null && !r.getPhone().isBlank() ? r.getPhone().trim() : customer.phone());
        if (c.getPhone() == null || c.getPhone().isBlank()) {
            throw new AfriException("The customer has no phone number; give one", ResponseEnum.VALIDATION_ERROR);
        }
        c.setReference(newReference());
        c.setProvider(r.getProvider() == null ? "CLICKPESA" : r.getProvider());
        c.setMethod(r.getMethod() == null ? "MOBILE_MONEY" : r.getMethod());
        c.setAmount(r.getAmount());
        c.setStatus(CollectionStatus.PENDING);
        c.setCreatedBy(ctx.userId());
        c = collectionRepository.save(c);
        return CollectionResponse.from(send(c, customer.displayName(), r.getEmail() != null ? r.getEmail() : customer.email()));
    }

    /** Asks payment-service for the latest status and applies it if final (when a Kafka result is late or missed). */
    public CollectionResponse refresh(UUID collectionId, AuthContext ctx) {
        PaymentCollection c = find(collectionId, ctx);
        RemotePayment p;
        try {
            p = client.status(c.getProvider(), c.getReference(), system).getData();
        } catch (FeignException e) {
            throw new AfriException("payment-service could not be asked: " + remoteMessage(e), ResponseEnum.VALIDATION_ERROR);
        }
        if (p == null) return CollectionResponse.from(c);
        c.setRemoteStatus(p.getStatus());
        c.setAttempt(p.getAttempt());
        c.setPaymentReference(p.getPaymentReference());
        c = collectionRepository.save(c);
        if (isFinal(p.getStatus())) {
            PaymentResultEvent result = new PaymentResultEvent(null, system, c.getReference(), p.getAttempt(), p.getPaymentReference(), p.getStatus(),
                    p.getAmount(), p.getCurrency(), p.getProvider(), p.getPaymentId(), p.getProviderReference(), p.getChannel(), p.getMessage(),
                    p.getMethod(), null, p.getMessage(), null);
            c = apply(result);
        }
        return CollectionResponse.from(c);
    }

    /** After FAILED or CANCELLED, payment-service starts a new attempt for the same reference. */
    public CollectionResponse retry(UUID collectionId, AuthContext ctx) {
        PaymentCollection c = find(collectionId, ctx);
        if (c.getStatus() != CollectionStatus.FAILED && c.getStatus() != CollectionStatus.CANCELLED) {
            throw new AfriException("Only a failed or cancelled collection can be tried again", ResponseEnum.VALIDATION_ERROR);
        }
        CustomerContactView customer = customerService.getContact(c.getTenantId(), c.getCustomerId());
        c.setStatus(CollectionStatus.PENDING);
        c.setMessage(null);
        return CollectionResponse.from(send(collectionRepository.save(c), customer.displayName(), customer.email()));
    }

    private PaymentCollection send(PaymentCollection c, String name, String email) {
        String description = (c.getPurpose() == CollectionPurpose.LOAN_REPAYMENT ? "Loan repayment " : "Savings deposit ") + c.getTargetRef();
        RemotePaymentRequest request = new RemotePaymentRequest(system, c.getReference(), c.getMethod(), c.getAmount(), c.getCurrency(), description,
                name, email, c.getPhone(), c.getPhone(), new RemoteCustomer(name, c.getPhone(), email));
        try {
            RemotePayment p = client.create(c.getProvider().toLowerCase(Locale.ROOT), request).getData();
            if (p != null) {
                c.setRemoteStatus(p.getStatus());
                c.setAttempt(p.getAttempt());
                c.setPaymentReference(p.getPaymentReference());
                c.setControlNumber(p.getControlNumber());
                c.setPaymentUrl(p.getPaymentUrl());
                c.setMessage(p.getMessage());
            }
        } catch (FeignException e) {
            if (e.status() == 400) {
                // the provider or payment-service refused it: nothing was charged
                c.setStatus(CollectionStatus.FAILED);
                c.setMessage(remoteMessage(e));
            } else {
                // timeout or 5xx: the prompt may have gone out; never start a second payment, wait for the result
                c.setMessage("Waiting for payment-service to confirm (" + (e.status() < 0 ? "no answer" : "HTTP " + e.status()) + ")");
            }
        }
        log.info("Collection {} ({} {} for {}) is {}", c.getReference(), c.getAmount(), c.getMethod(), c.getTargetRef(), c.getStatus());
        return collectionRepository.save(c);
    }

    // ---------------------------------------------------------------- results

    /**
     * Applies a final result (BP-35 step 4). Safe to call more than once for the same result. A SUCCESS is posted to
     * the loan or savings account, even after an earlier FAILED (money can arrive late); if the account refuses it the
     * money goes to suspense for a user to route or refund.
     */
    public PaymentCollection apply(PaymentResultEvent e) {
        PaymentCollection c = collectionRepository.findByReference(e.getReference()).orElse(null);
        if (c == null) {
            log.warn("Payment result for unknown reference {} ignored", e.getReference());
            return null;
        }
        c.setRemoteStatus(e.getStatus());
        c.setAttempt(e.getAttempt());
        if (e.getPaymentReference() != null) c.setPaymentReference(e.getPaymentReference());
        switch (e.getStatus() == null ? "" : e.getStatus()) {
            case "SUCCESS" -> {
                if (c.getStatus() != CollectionStatus.PENDING && c.getStatus() != CollectionStatus.FAILED && c.getStatus() != CollectionStatus.CANCELLED) {
                    return collectionRepository.save(c); // already applied
                }
                BigDecimal paid = e.getAmount() != null ? e.getAmount() : c.getAmount();
                c.setPaidAmount(paid);
                c.setPaidAt(e.getPaidAt() == null ? LocalDateTime.now() : parseTime(e.getPaidAt()));
                c.setTransactionId(e.getTransactionId());
                c.setChannel(e.getChannel());
                String note = paid.compareTo(c.getAmount()) != 0 ? "Collected " + paid.toPlainString() + " instead of " + c.getAmount().toPlainString() + ". " : "";
                try {
                    c.setPostingId(router.post(c.getTenantId(), new PaymentRouter.Target(c.getTargetType(), c.getTargetId()), paid,
                            c.getPaymentReference() != null ? c.getPaymentReference() : c.getReference(), narration(c), PaymentRouter.SYSTEM_USER));
                    c.setStatus(CollectionStatus.POSTED);
                    c.setMessage(note.isEmpty() ? null : note.trim());
                } catch (AfriException ex) {
                    c.setSuspenseJournalId(router.suspense(c.getTenantId(), paid, c.getCurrency(), clearingAccount, suspenseAccount, true,
                            "COLLECTION_SUSPENSE:" + c.getId(), "Payment " + c.getReference() + " not accepted by " + c.getTargetRef(), PaymentRouter.SYSTEM_USER));
                    c.setStatus(CollectionStatus.NEEDS_ATTENTION);
                    c.setMessage(note + c.getTargetRef() + " refused the payment: " + ex.getMessage());
                }
            }
            case "FAILED", "CANCELLED" -> {
                if (c.getStatus() == CollectionStatus.PENDING) {
                    c.setStatus(CollectionStatus.valueOf(e.getStatus()));
                    c.setMessage(e.getFailureReason() != null ? e.getFailureReason() : e.getMessage());
                }
            }
            case "REFUNDED" -> {
                if (c.getStatus() == CollectionStatus.NEEDS_ATTENTION) {
                    clearSuspense(c, "COLLECTION_REFUND:" + c.getId(), "Collection refunded by the provider", PaymentRouter.SYSTEM_USER);
                    c.setStatus(CollectionStatus.REFUNDED);
                } else if (c.getStatus() == CollectionStatus.POSTED || c.getStatus() == CollectionStatus.RESOLVED) {
                    c.setStatus(CollectionStatus.REFUNDED);
                    c.setMessage("The provider refunded this payment after it was posted: reverse transaction " + c.getPostingId());
                }
            }
            default -> log.warn("Payment result {} for {} not understood", e.getStatus(), e.getReference());
        }
        log.info("Payment result {} applied to {}: {}", e.getStatus(), c.getReference(), c.getStatus());
        return collectionRepository.save(c);
    }

    /** Kafka payload of payment-service, parsed leniently. */
    public PaymentResultEvent parse(String payload) {
        return jsonMapper.readValue(payload, PaymentResultEvent.class);
    }

    public boolean ours(PaymentResultEvent e) {
        return system.equalsIgnoreCase(e.getSystem());
    }

    // ---------------------------------------------------------------- suspense

    public CollectionResponse resolve(UUID collectionId, ResolveRequest r, AuthContext ctx) {
        PaymentCollection c = needsAttention(collectionId, ctx);
        PaymentRouter.Target target = router.resolve(c.getTenantId(), r.getReference())
                .orElseThrow(() -> new AfriException("No loan or savings account matches " + r.getReference(), ResponseEnum.VALIDATION_ERROR));
        UUID posting = router.post(c.getTenantId(), target, c.getPaidAmount(), c.getPaymentReference() + "-R", narration(c), ctx.userId());
        clearSuspense(c, "COLLECTION_SUSPENSE_CLEARED:" + c.getId(), "Payment " + c.getReference() + " routed to " + r.getReference().trim(), ctx.userId());
        c.setTargetType(target.type());
        c.setTargetId(target.id());
        c.setTargetRef(r.getReference().trim().toUpperCase(Locale.ROOT));
        c.setPostingId(posting);
        c.setStatus(CollectionStatus.RESOLVED);
        c.setMessage("Routed to " + c.getTargetRef() + (r.getComment() == null ? "" : ": " + r.getComment()));
        c.setResolvedBy(ctx.userId());
        c.setResolvedAt(LocalDateTime.now());
        return CollectionResponse.from(collectionRepository.save(c));
    }

    public CollectionResponse refund(UUID collectionId, String reason, AuthContext ctx) {
        PaymentCollection c = needsAttention(collectionId, ctx);
        clearSuspense(c, "COLLECTION_REFUND:" + c.getId(), "Payment " + c.getReference() + " refunded", ctx.userId());
        c.setStatus(CollectionStatus.REFUNDED);
        c.setMessage("Refunded: " + reason.trim());
        c.setResolvedBy(ctx.userId());
        c.setResolvedAt(LocalDateTime.now());
        return CollectionResponse.from(collectionRepository.save(c));
    }

    private void clearSuspense(PaymentCollection c, String key, String description, UUID actorId) {
        router.suspense(c.getTenantId(), c.getPaidAmount(), c.getCurrency(), clearingAccount, suspenseAccount, false, key, description, actorId);
    }

    // ---------------------------------------------------------------- unresolved suspense (BP-35 step 5)

    /** Scheduled run of {@link #refundStale()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @org.springframework.scheduling.annotation.Scheduled(cron = "${payment.service.suspense.refund-cron:0 0 7 * * *}")
    @SchedulerLock(name = "suspenseRefunds", lockAtMostFor = "PT30M")
    public void scheduledRefundStale() {
        refundStale();
    }

    /**
     * Daily: a payment left in suspense longer than {@code payment.service.suspense.refund-after-days} is refunded to the
     * phone that paid it, by mobile-money payout; suspense is cleared only when the refund is paid. Without payouts the
     * items are listed in the log for a person to refund by hand.
     */
    public int refundStale() {
        LocalDateTime before = LocalDateTime.now().minusDays(refundAfterDays);
        int n = 0;
        for (PaymentCollection c : collectionRepository.findTop200ByStatusAndPaidAtBefore(CollectionStatus.NEEDS_ATTENTION, before)) {
            if (mobilePayouts == null || !mobilePayouts.enabled() || transactions == null) {
                log.warn("SUSPENSE_OVERDUE {} {} {} unresolved since {}: refund it", c.getReference(), c.getPaidAmount(), c.getCurrency(), c.getPaidAt());
                continue;
            }
            if (c.getMessage() != null && c.getMessage().startsWith("Refund sent")) continue;
            try {
                transactions.executeWithoutResult(s -> {
                    mobilePayouts.request(new MobilePayouts.Request(c.getTenantId(), tz.com.microfinace.payments.entities.MobilePayout.Kind.COLLECTION_REFUND,
                            c.getId(), c.getReference(), c.getPaidAmount(), c.getCurrency(), c.getPhone(), null, null, PaymentRouter.SYSTEM_USER));
                    c.setMessage("Refund sent: unresolved for " + refundAfterDays + " days");
                    collectionRepository.save(c);
                });
                n++;
            } catch (RuntimeException e) {
                log.warn("Refund of {} not started: {}", c.getReference(), e.getMessage());
            }
        }
        return n;
    }

    /** The refund payout's outcome: paid clears suspense; not paid leaves the item for a person. */
    @org.springframework.context.event.EventListener
    @org.springframework.transaction.annotation.Transactional
    public void onRefundSettled(MobilePayoutSettled e) {
        if (e.kind() != tz.com.microfinace.payments.entities.MobilePayout.Kind.COLLECTION_REFUND) return;
        PaymentCollection c = collectionRepository.findByIdAndTenantId(e.targetId(), e.tenantId()).orElse(null);
        if (c == null || c.getStatus() != CollectionStatus.NEEDS_ATTENTION) return;
        if (!e.paid()) {
            c.setMessage("Refund failed: route or refund by hand");
            collectionRepository.save(c);
            return;
        }
        clearSuspense(c, "COLLECTION_REFUND:" + c.getId(), "Payment " + c.getReference() + " refunded to the payer (" + e.reference() + ")", e.actorId());
        c.setStatus(CollectionStatus.REFUNDED);
        c.setMessage("Refunded to the payer's phone (" + e.reference() + ")");
        c.setResolvedAt(LocalDateTime.now());
        collectionRepository.save(c);
    }

    // ---------------------------------------------------------------- queries

    public Page<CollectionResponse> search(CollectionStatus status, Pageable pageable, AuthContext ctx) {
        return collectionRepository.search(requireTenant(ctx), status, pageable).map(CollectionResponse::from);
    }

    public CollectionResponse get(UUID collectionId, AuthContext ctx) {
        return CollectionResponse.from(find(collectionId, ctx));
    }

    private PaymentCollection needsAttention(UUID id, AuthContext ctx) {
        PaymentCollection c = find(id, ctx);
        if (c.getStatus() != CollectionStatus.NEEDS_ATTENTION) {
            throw new AfriException("The payment is " + c.getStatus() + ", not waiting in suspense", ResponseEnum.VALIDATION_ERROR);
        }
        return c;
    }

    private PaymentCollection find(UUID id, AuthContext ctx) {
        return collectionRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Payment collection not found", ResponseEnum.NOT_FOUND));
    }

    private static String narration(PaymentCollection c) {
        return "Paid via " + c.getProvider() + " " + c.getMethod() + (c.getChannel() == null ? "" : " (" + c.getChannel() + ")") + " ref " + c.getPaymentReference();
    }

    private String remoteMessage(FeignException e) {
        try {
            Map<?, ?> body = jsonMapper.readValue(e.contentUTF8(), Map.class);
            Object message = body.get("message");
            return message != null ? message.toString() : e.getMessage();
        } catch (Exception ex) {
            return e.status() < 0 ? "payment-service is not reachable" : "HTTP " + e.status();
        }
    }

    private static boolean isFinal(String status) {
        return "SUCCESS".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status) || "REFUNDED".equals(status);
    }

    private static LocalDateTime parseTime(String value) {
        try {
            return LocalDateTime.parse(value);
        } catch (Exception e) {
            return LocalDateTime.now();
        }
    }

    private static String newReference() {
        StringBuilder sb = new StringBuilder("MF");
        for (int i = 0; i < 16; i++) sb.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        return sb.toString();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Payments belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }
}
