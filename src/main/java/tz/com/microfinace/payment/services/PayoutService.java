package tz.com.microfinace.payment.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.PayoutGate;
import tz.com.microfinace.payment.entities.PaymentOrder;
import tz.com.microfinace.payment.entities.RailSettings;
import tz.com.microfinace.payment.repositories.PaymentOrderRepository;
import tz.com.microfinace.payment.repositories.RailSettingsRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Payouts on a rail with confirmation of payee (BP-58, FR-LON-14, US-34-02). The payee's account is checked with
 * the scheme before the payout is requested: a match is ready; a close match (or no answer) is held until an officer
 * records the customer's confirmation and a checker approves; no match blocks it until the payee is corrected. The
 * disbursement posts Dr portfolio, Cr outbound clearing (2495); after it commits, a signed pacs.008 goes out and the
 * pacs.002 settles it (Dr 2495, Cr bank) or rejects it with the ISO reason, the money staying in clearing for
 * operations to correct and send again.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayoutService implements PayoutGate {
    private final RailSettingsRepository settingsRepository;
    private final PaymentOrderRepository orderRepository;
    private final PaymentRail rail;
    private final RailSigner signer;
    private final IntegrationSecrets secrets;
    private final LoanApplicationService applicationService;
    private final CustomerService customerService;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final PlatformTransactionManager transactionManager;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.integration.services.ConnectionTester connectionTester;

    public record SettingsRequest(String scheme, String endpointUrl, String ourBic, String ourAccount, String ourName, String ourTown, String ourCountry,
                                  BigDecimal matchThreshold, BigDecimal closeMatchThreshold, String sharedSecret) {
    }

    public record PayeeRequest(UUID applicationId, String account, String agent, String town, String country) {
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public RailSettings settings(AuthContext ctx) {
        return settingsRepository.findByTenantId(tenant(ctx)).orElseThrow(() -> new AfriException("No payment rail is set up", ResponseEnum.NOT_FOUND));
    }

    @Transactional
    public RailSettings configure(SettingsRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.scheme() == null || r.endpointUrl() == null || r.ourBic() == null || r.ourAccount() == null || r.ourName() == null || r.ourTown() == null
                || r.ourCountry() == null) {
            throw new AfriException("Give the scheme, endpoint, BIC, account, name, town and country", ResponseEnum.VALIDATION_ERROR);
        }
        if (!r.ourBic().matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?")) throw new AfriException("The BIC is 8 or 11 characters", ResponseEnum.VALIDATION_ERROR);
        if (!r.endpointUrl().startsWith("https://") && !r.endpointUrl().startsWith("http://localhost") && !r.endpointUrl().startsWith("http://127.0.0.1")) {
            throw new AfriException("The rail endpoint is HTTPS", ResponseEnum.VALIDATION_ERROR);
        }
        RailSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            RailSettings n = new RailSettings();
            n.setTenantId(tenantId);
            n.setCreatedBy(ctx.userId());
            return n;
        });
        s.setScheme(r.scheme().trim().toUpperCase(Locale.ROOT));
        s.setEndpointUrl(r.endpointUrl().trim().replaceAll("/+$", ""));
        s.setOurBic(r.ourBic());
        s.setOurAccount(r.ourAccount().trim());
        s.setOurName(r.ourName().trim());
        s.setOurTown(r.ourTown().trim());
        s.setOurCountry(r.ourCountry().trim().toUpperCase(Locale.ROOT));
        if (r.matchThreshold() != null) s.setMatchThreshold(r.matchThreshold());
        if (r.closeMatchThreshold() != null) s.setCloseMatchThreshold(r.closeMatchThreshold());
        if (s.getCloseMatchThreshold().compareTo(s.getMatchThreshold()) >= 0) throw new AfriException("The close-match threshold is below the match threshold", ResponseEnum.VALIDATION_ERROR);
        if (r.sharedSecret() != null && !r.sharedSecret().isBlank()) secrets.write(tenantId, RailSigner.PROVIDER, Map.of("sharedSecret", r.sharedSecret()));
        s.setUpdatedBy(ctx.userId());
        // BP-01 step 9: the rail is used only while its endpoint answers; a failed test switches it off, not the institution
        s.setActive(connectionTester == null || connectionTester.test(tenantId, "payment-rail", s.getEndpointUrl()).isOk());
        return settingsRepository.save(s);
    }

    // ---------------------------------------------------------------- confirmation of payee (steps 1 to 3)

    @Transactional
    public PaymentOrder create(PayeeRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        RailSettings rs = rail(tenantId);
        if (r == null || r.applicationId() == null || r.account() == null || r.account().isBlank() || r.agent() == null || r.agent().isBlank()) {
            throw new AfriException("Give the application, the payee's account and bank", ResponseEnum.VALIDATION_ERROR);
        }
        ApplicationResponse a = applicationService.get(r.applicationId(), ctx);
        if (!"ACCEPTED".equals(a.getStatus().name())) throw new AfriException("The application is " + a.getStatus() + "; payouts are prepared once accepted", ResponseEnum.VALIDATION_ERROR);
        PaymentOrder o = new PaymentOrder();
        o.setTenantId(tenantId);
        o.setOrderNo(DocumentNumbers.next("PO", no -> orderRepository.existsByTenantIdAndOrderNo(tenantId, no)));
        o.setPurpose("LOAN_DISBURSEMENT");
        o.setApplicationId(a.getId());
        o.setCustomerId(a.getCustomerId());
        o.setBranchId(a.getBranchId());
        o.setCurrency(a.getCurrency());
        o.setExpectedName(customerService.getContact(tenantId, a.getCustomerId()).displayName());
        o.setCreatedBy(ctx.userId());
        payee(o, r);
        check(rs, o);
        return orderRepository.save(o);
    }

    /** New payee details (after NO_MATCH, a held check, or a rejection) are checked again. */
    @Transactional
    public PaymentOrder correct(UUID id, PayeeRequest r, AuthContext ctx) {
        PaymentOrder o = find(id, ctx);
        if (!EnumSet.of(PaymentOrder.Status.PAYEE_MISMATCH, PaymentOrder.Status.HELD_FOR_CONFIRMATION, PaymentOrder.Status.REJECTED, PaymentOrder.Status.READY)
                .contains(o.getStatus())) {
            throw new AfriException("The order is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        payee(o, r);
        o.setOverrideReason(null);
        o.setOverrideBy(null);
        o.setOverrideApprovedBy(null);
        check(rail(o.getTenantId()), o);
        o.setUpdatedBy(ctx.userId());
        return orderRepository.save(o);
    }

    /** A held check: the officer confirmed with the customer and records why the payout may go (step 3). */
    @Transactional
    public PaymentOrder requestOverride(UUID id, String reason, AuthContext ctx) {
        PaymentOrder o = find(id, ctx);
        if (o.getStatus() == PaymentOrder.Status.PAYEE_MISMATCH) throw new AfriException("No match cannot be overridden; correct the payee details", ResponseEnum.VALIDATION_ERROR);
        if (o.getStatus() != PaymentOrder.Status.HELD_FOR_CONFIRMATION) throw new AfriException("The order is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (reason == null || reason.isBlank()) throw new AfriException("Record how the customer confirmed the account", ResponseEnum.VALIDATION_ERROR);
        o.setOverrideReason(reason.trim());
        o.setOverrideBy(ctx.userId());
        o.setStatus(PaymentOrder.Status.OVERRIDE_PENDING);
        return orderRepository.save(o);
    }

    @Transactional
    public PaymentOrder approveOverride(UUID id, AuthContext ctx) {
        PaymentOrder o = find(id, ctx);
        if (o.getStatus() != PaymentOrder.Status.OVERRIDE_PENDING) throw new AfriException("The order is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(o.getOverrideBy(), ctx.userId());
        o.setOverrideApprovedBy(ctx.userId());
        o.setStatus(PaymentOrder.Status.READY);
        log.warn("PAYEE_OVERRIDE {} {} ({}): {} approved by {}", o.getOrderNo(), o.getMatchResult(), o.getReturnedName(), o.getOverrideReason(), ctx.userId());
        return orderRepository.save(o);
    }

    private void payee(PaymentOrder o, PayeeRequest r) {
        if (r == null || r.account() == null || r.account().isBlank() || r.agent() == null || r.agent().isBlank()) {
            throw new AfriException("Give the payee's account and bank", ResponseEnum.VALIDATION_ERROR);
        }
        o.setPayeeAccount(r.account().replaceAll("\\s", "").toUpperCase(Locale.ROOT));
        o.setPayeeAgent(r.agent().trim().toUpperCase(Locale.ROOT));
        o.setPayeeTown(r.town());
        o.setPayeeCountry(r.country() == null ? null : r.country().toUpperCase(Locale.ROOT));
    }

    private void check(RailSettings rs, PaymentOrder o) {
        Optional<String> name = rail.payeeName(rs, o.getPayeeAccount(), o.getPayeeAgent());
        o.setCheckedAt(LocalDateTime.now());
        o.setReturnedName(name.orElse(null));
        if (name.isEmpty()) {
            o.setMatchResult(PaymentOrder.Match.UNAVAILABLE);
            o.setMatchScore(null);
            o.setStatus(PaymentOrder.Status.HELD_FOR_CONFIRMATION);
            return;
        }
        BigDecimal score = NameMatcher.score(o.getExpectedName(), name.get());
        o.setMatchScore(score);
        if (score.compareTo(rs.getMatchThreshold()) >= 0) {
            o.setMatchResult(PaymentOrder.Match.MATCH);
            o.setStatus(PaymentOrder.Status.READY);
        } else if (score.compareTo(rs.getCloseMatchThreshold()) >= 0) {
            o.setMatchResult(PaymentOrder.Match.CLOSE_MATCH);
            o.setStatus(PaymentOrder.Status.HELD_FOR_CONFIRMATION);
        } else {
            o.setMatchResult(PaymentOrder.Match.NO_MATCH);
            o.setStatus(PaymentOrder.Status.PAYEE_MISMATCH);
        }
        log.info("PAYEE_CHECK {} {} '{}' vs '{}' score {}", o.getOrderNo(), o.getMatchResult(), o.getExpectedName(), name.get(), score);
    }

    // ---------------------------------------------------------------- the payout (steps 4 and 5)

    @Override
    @Transactional(readOnly = true)
    public void requireReady(UUID tenantId, String orderNo, UUID applicationId) {
        PaymentOrder o = orderRepository.findByTenantIdAndOrderNo(tenantId, orderNo)
                .orElseThrow(() -> new AfriException("Payment order " + orderNo + " not found", ResponseEnum.VALIDATION_ERROR));
        if (!applicationId.equals(o.getApplicationId())) throw new AfriException("Payment order " + orderNo + " is for another application", ResponseEnum.VALIDATION_ERROR);
        if (o.getStatus() != PaymentOrder.Status.READY) {
            throw new AfriException("Payment order " + orderNo + " is " + o.getStatus() + " (payee check " + o.getMatchResult() + "); it cannot be paid out yet", ResponseEnum.VALIDATION_ERROR);
        }
    }

    @Override
    @Transactional
    public void release(UUID tenantId, String orderNo, UUID loanId, String loanNo, BigDecimal amount, String currency, UUID branchId, UUID actorId) {
        PaymentOrder o = orderRepository.findByTenantIdAndOrderNo(tenantId, orderNo).orElseThrow();
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.OUTBOUND_CLEARING, actorId);
        o.setLoanId(loanId);
        o.setLoanNo(loanNo);
        o.setAmount(amount);
        o.setCurrency(currency);
        o.setBranchId(branchId);
        o.setReleasedBy(actorId);
        orderRepository.save(o);
        UUID id = o.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // the money leaves only once the disbursement is committed
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendInOwnTransaction(id);
                }
            });
        } else {
            sendInOwnTransaction(id);
        }
    }

    /** Sends again after a rejection was corrected or a send failed. */
    @Transactional
    public PaymentOrder resend(UUID id, AuthContext ctx) {
        PaymentOrder o = find(id, ctx);
        if (o.getAmount() == null) throw new AfriException("The order has not been released by a disbursement", ResponseEnum.VALIDATION_ERROR);
        if (o.getStatus() != PaymentOrder.Status.READY && o.getStatus() != PaymentOrder.Status.SEND_FAILED) {
            throw new AfriException("The order is " + o.getStatus() + (o.getStatus() == PaymentOrder.Status.REJECTED ? "; correct the payee first" : ""), ResponseEnum.VALIDATION_ERROR);
        }
        send(o);
        return orderRepository.save(o);
    }

    void sendInOwnTransaction(UUID id) {
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        t.executeWithoutResult(status -> {
            PaymentOrder o = orderRepository.findById(id).orElseThrow();
            send(o);
            orderRepository.save(o);
        });
    }

    private void send(PaymentOrder o) {
        RailSettings rs = rail(o.getTenantId());
        String stamp = String.valueOf(System.currentTimeMillis() % 1_000_000); // a new id for every send (ISO: at most 35 characters)
        o.setMsgId("MF" + o.getOrderNo().replace("-", "") + "M" + stamp);
        o.setEndToEndId(o.getOrderNo().replace("-", "") + "E" + stamp);
        o.setUetr(UUID.randomUUID().toString());
        String xml = Iso20022.pacs008(new Iso20022.CreditTransfer(o.getMsgId(), o.getEndToEndId(), o.getUetr(), o.getAmount(), o.getCurrency(), LocalDate.now(),
                new Iso20022.Party(rs.getOurName(), rs.getOurAccount(), rs.getOurBic(), rs.getOurTown(), rs.getOurCountry()),
                new Iso20022.Party(o.getReturnedName() != null ? o.getReturnedName() : o.getExpectedName(), o.getPayeeAccount(), o.getPayeeAgent(), o.getPayeeTown(),
                        o.getPayeeCountry() != null ? o.getPayeeCountry() : rs.getOurCountry()), o.getLoanNo() == null ? o.getOrderNo() : o.getLoanNo()));
        o.setPacs008(xml);
        o.setSentAt(LocalDateTime.now());
        o.setStatus(PaymentOrder.Status.SENT);
        try {
            String answer = rail.send(rs, xml, signer.sign(o.getTenantId(), xml));
            if (answer != null && !answer.isBlank()) {
                o.setPacs002(answer);
                Iso20022.pacs002(answer).stream().filter(s -> o.getEndToEndId().equals(s.originalEndToEndId())).findFirst().ifPresent(s -> apply(o, s));
            }
        } catch (RuntimeException e) {
            o.setStatus(PaymentOrder.Status.SEND_FAILED);
            o.setStatusDetail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(300, e.getMessage().length())));
            log.warn("PAYOUT_SEND_FAILED {}: {}", o.getOrderNo(), o.getStatusDetail());
        }
    }

    /** A pacs.002 status (step 5): settles, rejects with the ISO reason, or leaves it pending. */
    void apply(PaymentOrder o, Iso20022.Status s) {
        if (o.getStatus() == PaymentOrder.Status.SETTLED) return;
        if (s.accepted()) settle(o, "pacs.002 " + s.status());
        else if (s.rejected()) {
            o.setStatus(PaymentOrder.Status.REJECTED);
            o.setStatusReason(s.reasonCode());
            o.setStatusDetail(s.reasonText());
            log.warn("PAYOUT_REJECTED {} {}: {} {}", o.getOrderNo(), o.getEndToEndId(), s.reasonCode(), s.reasonText());
        }
    }

    /** The money left the institution's bank account: Dr outbound clearing, Cr bank. */
    void settle(PaymentOrder o, String how) {
        LoanBook.ChannelLeg bank = loanBook.channel(o.getTenantId(), o.getBranchId(), Channel.BANK, null, false, o.getAmount(), o.getCurrency());
        o.setSettlementJournalId(postingService.post(new PostingService.Posting(o.getTenantId(), "PAYOUT_SETTLED:" + o.getId(), "PAYOUT_SETTLED", LocalDate.now(),
                "Payout " + o.getOrderNo() + " of " + o.getLoanNo() + " settled (" + how + ")", o.getCurrency(), List.of(
                PostingService.Line.debit(LoanBook.OUTBOUND_CLEARING, o.getBranchId(), o.getAmount()), PostingService.Line.credit(bank.accountCode(), bank.branchId(), o.getAmount())),
                o.getReleasedBy())).getId());
        o.setStatus(PaymentOrder.Status.SETTLED);
        o.setSettledAt(LocalDateTime.now());
        log.info("PAYOUT_SETTLED {} {} {} ({})", o.getOrderNo(), o.getAmount(), o.getEndToEndId(), how);
    }

    /** A pacs.002 the scheme sends later (asynchronous schemes), signed. */
    @Transactional
    public List<String> statusReport(UUID tenantId, String xml) {
        List<String> out = new ArrayList<>();
        for (Iso20022.Status s : Iso20022.pacs002(xml)) {
            orderRepository.findByTenantIdAndEndToEndId(tenantId, s.originalEndToEndId()).ifPresentOrElse(o -> {
                o.setPacs002(xml);
                apply(o, s);
                orderRepository.save(o);
                out.add(o.getOrderNo() + " " + o.getStatus());
            }, () -> out.add(s.originalEndToEndId() + " unknown"));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<PaymentOrder> orders(Collection<PaymentOrder.Status> statuses, AuthContext ctx) {
        return orderRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenant(ctx), statuses == null || statuses.isEmpty() ? EnumSet.allOf(PaymentOrder.Status.class) : statuses);
    }

    @Transactional(readOnly = true)
    public PaymentOrder get(UUID id, AuthContext ctx) {
        return find(id, ctx);
    }

    /** Released payouts not yet settled, against outbound clearing (2495) at end of day. */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> inClearing(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (PaymentOrder o : orderRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenantId, EnumSet.complementOf(EnumSet.of(PaymentOrder.Status.CANCELLED)))) {
            String key = LoanBook.OUTBOUND_CLEARING + "|" + o.getCurrency();
            out.putIfAbsent(key, BigDecimal.ZERO); // a settled order still shows its currency, so a leftover in 2495 is a break
            boolean released = o.getAmount() != null && o.getLoanId() != null;
            if (released && o.getStatus() != PaymentOrder.Status.SETTLED) out.merge(key, o.getAmount(), BigDecimal::add);
        }
        return out;
    }

    RailSettings rail(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).filter(RailSettings::isActive).orElseThrow(() -> new AfriException("No payment rail is set up", ResponseEnum.VALIDATION_ERROR));
    }

    private PaymentOrder find(UUID id, AuthContext ctx) {
        return orderRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Payment order not found", ResponseEnum.NOT_FOUND));
    }

    static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
