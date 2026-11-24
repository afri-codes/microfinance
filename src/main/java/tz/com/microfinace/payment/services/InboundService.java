package tz.com.microfinace.payment.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.payment.entities.InboundCredit;
import tz.com.microfinace.payment.entities.PaymentOrder;
import tz.com.microfinace.payment.repositories.InboundCreditRepository;
import tz.com.microfinace.payment.repositories.PaymentOrderRepository;
import tz.com.microfinace.payments.entities.TargetType;
import tz.com.microfinace.payments.services.PaymentRouter;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.util.*;

/**
 * Money and statements from the rail (BP-58 inbound and step 6). A credit (pacs.008, or a camt.054/053 credit entry
 * not yet seen) is applied once by its end-to-end id and routed by its payment reference to a loan or savings
 * account as for mobile money (BP-35), else held in suspense. Debit entries are matched to payouts: a payout still
 * waiting for its pacs.002 is settled by the statement; a different amount is a break.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InboundService {
    static final String SUSPENSE = "2410";

    private final InboundCreditRepository creditRepository;
    private final PaymentOrderRepository orderRepository;
    private final PaymentRouter router;
    private final LoanService loanService;
    private final SavingsService savingsService;
    private final PayoutService payouts;
    private final LoanBook loanBook;
    private final PlatformTransactionManager transactionManager;

    public record StatementResult(int entries, int payoutsMatched, int payoutsSettled, int creditsApplied, int creditsToSuspense, int alreadySeen, List<String> breaks) {
    }

    /** Credits received on the rail (inbound pacs.008); each in its own transaction. */
    public List<InboundCredit> credits(UUID tenantId, String xml) {
        List<InboundCredit> out = new ArrayList<>();
        for (Iso20022.CreditTransfer t : parse(() -> Iso20022.inboundPacs008(xml))) {
            out.add(credit(tenantId, "PACS008", t.endToEndId(), t.uetr(), t.amount(), t.currency(), t.debtor().name(), t.debtor().account(), t.remittance()));
        }
        return out;
    }

    /** A camt.054 notification or camt.053 statement (step 6). */
    @Transactional
    public StatementResult statement(String xml, AuthContext ctx) {
        UUID tenantId = PayoutService.tenant(ctx);
        List<Iso20022.Entry> entries = parse(() -> Iso20022.camtEntries(xml));
        int matched = 0, settled = 0, applied = 0, suspense = 0, seen = 0;
        List<String> breaks = new ArrayList<>();
        for (Iso20022.Entry e : entries) {
            if (!e.credit()) {
                Optional<PaymentOrder> o = e.endToEndId() == null ? Optional.empty() : orderRepository.findByTenantIdAndEndToEndId(tenantId, e.endToEndId());
                if (o.isEmpty()) {
                    breaks.add("debit " + e.amount() + " " + e.currency() + " (" + e.endToEndId() + ") matches no payout");
                    continue;
                }
                PaymentOrder p = o.get();
                if (p.getAmount() == null || p.getAmount().compareTo(e.amount()) != 0) {
                    breaks.add("payout " + p.getOrderNo() + " is " + p.getAmount() + " but the bank debited " + e.amount());
                    continue;
                }
                matched++;
                if (p.getStatus() == PaymentOrder.Status.SENT || p.getStatus() == PaymentOrder.Status.SEND_FAILED) {
                    payouts.settle(p, "camt " + (e.bookingDate() == null ? "" : e.bookingDate()));
                    orderRepository.save(p);
                    settled++;
                } else if (p.getStatus() == PaymentOrder.Status.REJECTED) {
                    breaks.add("payout " + p.getOrderNo() + " was rejected (" + p.getStatusReason() + ") but the bank debited it");
                }
            } else {
                if (e.endToEndId() != null && creditRepository.findByTenantIdAndEndToEndId(tenantId, e.endToEndId()).isPresent()) {
                    seen++;
                    continue;
                }
                String id = e.endToEndId() != null ? e.endToEndId() : "CAMT-" + e.bookingDate() + "-" + e.amount() + "-" + Objects.hashCode(e.remittance());
                InboundCredit c = credit(tenantId, "CAMT", id, null, e.amount(), e.currency(), e.counterpartyName(), e.counterpartyAccount(), e.remittance());
                if (c.getStatus() == InboundCredit.Status.APPLIED) applied++;
                else suspense++;
            }
        }
        log.info("RAIL_STATEMENT {} entries: {} payouts matched, {} settled, {} credits applied, {} to suspense, {} breaks", entries.size(), matched, settled, applied,
                suspense, breaks.size());
        return new StatementResult(entries.size(), matched, settled, applied, suspense, seen, breaks);
    }

    /** One credit, once: to the loan or savings account its reference names (Dr bank, Cr the account), else to suspense. */
    InboundCredit credit(UUID tenantId, String source, String endToEndId, String uetr, BigDecimal amount, String currency, String debtorName, String debtorAccount,
                         String remittance) {
        Optional<InboundCredit> seen = creditRepository.findByTenantIdAndEndToEndId(tenantId, endToEndId);
        if (seen.isPresent()) return seen.get();
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        InboundCredit c = new InboundCredit();
        c.setTenantId(tenantId);
        c.setEndToEndId(endToEndId);
        c.setUetr(uetr);
        c.setSource(source);
        c.setAmount(amount);
        c.setCurrency(currency);
        c.setDebtorName(debtorName);
        c.setDebtorAccount(debtorAccount);
        c.setRemittance(remittance);
        AuthContext system = new AuthContext(null, tenantId, null, "SYSTEM");
        Optional<PaymentRouter.Target> target = router.resolve(tenantId, remittance);
        String failure = null;
        if (target.isPresent()) {
            try {
                UUID txn = t.execute(status -> target.get().type() == TargetType.LOAN
                        ? loanService.repay(target.get().id(), new RepaymentRequest(amount, Channel.BANK, endToEndId, "Bank transfer from " + debtorName), "RAIL:" + endToEndId, system).getId()
                        : savingsService.deposit(target.get().id(), new TransactionRequest(amount, tz.com.microfinace.savings.entities.Channel.BANK, endToEndId,
                        "Bank transfer from " + debtorName, null, null, null), "RAIL:" + endToEndId, system).getId());
                c.setStatus(InboundCredit.Status.APPLIED);
                c.setTargetType(target.get().type().name());
                c.setTargetId(target.get().id());
                c.setTransactionId(txn);
            } catch (RuntimeException e) {
                failure = e.getMessage();
            }
        } else failure = "no loan or account matches the reference '" + remittance + "'";
        if (c.getStatus() == null) { // held for a user to route or refund, as for mobile money
            String bank = loanBook.channel(tenantId, null, Channel.BANK, null, true, amount, currency).accountCode();
            c.setJournalEntryId(router.suspense(tenantId, amount, currency, bank, SUSPENSE, true, "RAIL_SUSPENSE:" + endToEndId,
                    "Bank transfer " + endToEndId + " from " + debtorName + " held: " + failure, null));
            c.setStatus(InboundCredit.Status.SUSPENSE);
            c.setNote(failure == null ? null : failure.substring(0, Math.min(300, failure.length())));
            log.warn("RAIL_CREDIT_SUSPENSE {} {} {}: {}", endToEndId, amount, currency, failure);
        }
        return t.execute(status -> creditRepository.save(c));
    }

    private static <T> T parse(java.util.function.Supplier<T> p) {
        try {
            return p.get();
        } catch (IllegalArgumentException e) {
            throw new AfriException(e.getMessage(), ResponseEnum.VALIDATION_ERROR);
        }
    }
}
