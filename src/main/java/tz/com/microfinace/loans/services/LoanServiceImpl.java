package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.SettlementOfferRepository;
import tz.com.microfinace.loans.repositories.*;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class LoanServiceImpl implements LoanService {
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final LoanAllocationRepository allocationRepository;
    private final LoanBook book;
    private final LoanQueries queries;
    private final ProductCatalog productCatalog;
    private final PostingService postingService;
    private final TellerCash tellerCash;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionMonitor monitor;
    private final SettlementOfferRepository offerRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<LoanResponse> search(LoanStatus status, UUID customerId, UUID branchId, Pageable pageable, AuthContext ctx) {
        return loanRepository.search(requireTenant(ctx), status, customerId, branchId, pageable).map(l -> queries.response(l, false));
    }

    @Override
    @Transactional(readOnly = true)
    public LoanResponse get(UUID loanId, AuthContext ctx) {
        return queries.response(find(loanId, ctx), true);
    }

    @Override
    @Transactional
    public LoanTransactionResponse repay(UUID loanId, RepaymentRequest r, String idempotencyKey, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String key = key(r, idempotencyKey);
        Optional<LoanTransaction> replay = replay(tenantId, key, loanId);
        if (replay.isPresent()) return LoanTransactionResponse.from(replay.get());
        Loan loan = findActive(loanId, ctx);
        checkChannel(r);
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        LocalDate today = LocalDate.now();
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        BigDecimal outstanding = schedule.stream().map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (r.getAmount().compareTo(outstanding) > 0) {
            throw new AfriException("The balance is " + outstanding.toPlainString() + "; for an early payoff ask for the settlement quote",
                    ResponseEnum.VALIDATION_ERROR);
        }
        LoanBook.ChannelLeg leg = book.channel(tenantId, loan.getBranchId(), r.getChannel(), ctx.userId(), true, r.getAmount(), loan.getCurrency());
        // real-time AML (BP-61): money in is reported, not refused; paying off much of a new loan at once is a scenario (BP-38)
        boolean early = r.getAmount().multiply(BigDecimal.valueOf(2)).compareTo(outstanding) >= 0 && today.isBefore(loan.getDisbursedOn().plusDays(90));
        monitor.check(new TransactionMonitor.Check(tenantId, loan.getCustomerId(), "LOAN_REPAYMENT:" + (key != null ? key : "AML-" + UUID.randomUUID()),
                "LOAN_REPAYMENT", false, r.getChannel().name(), r.getAmount(), loan.getCurrency(), loan.getLoanNo(), null, null,
                early ? Set.of("EARLY_REPAYMENT") : Set.of(), ctx.userId()));
        List<LoanAllocation> allocations = book.allocate(schedule, r.getAmount(), v.getAllocationOrder(), today);

        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.REPAYMENT, r.getAmount(), r.getChannel(), today, ctx.userId());
        t.setExternalRef(blankToNull(r.getExternalRef()));
        t.setIdempotencyKey(key);
        t.setNarration(blankToNull(r.getNarration()));
        t = record(loan, v, t, allocations, schedule, leg, BigDecimal.ZERO, BigDecimal.ZERO, "LOAN_REPAYMENT:", "REPAYMENT_POSTED", "Repayment", ctx);
        if (paidAhead(schedule, allocations, today) && schedule.stream().anyMatch(i -> i.totalOutstanding().signum() > 0)) {
            book.remeasureDeferred(loan, schedule, v, today, "LOAN_EIR_REMEASURED:" + t.getId(), ctx.userId());
            instalmentRepository.saveAll(schedule);
            loanRepository.save(loan);
        }
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.REPAYMENT_POSTED, tenantId, loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                r.getAmount(), ctx.userId()));
        if (closeIfPaid(loan, schedule, CloseReason.PAID_OFF, today, ctx)) {
            eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_FULLY_PAID, tenantId, loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                    null, ctx.userId()));
        }
        return LoanTransactionResponse.from(t);
    }

    @Override
    @Transactional(readOnly = true)
    public PayoffQuote payoffQuote(UUID loanId, AuthContext ctx) {
        Loan loan = findActive(loanId, ctx);
        PayoffQuote q = book.payoff(loan, instalmentRepository.findByLoanIdOrderByNumber(loan.getId()),
                productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId()), LocalDate.now()).quote();
        BigDecimal discount = offer(loan).map(o -> o.getDiscount().min(q.getPenalties().add(q.getInterest()))).orElse(BigDecimal.ZERO);
        q.setDiscount(discount);
        q.setTotal(q.getTotal().subtract(discount));
        return q;
    }

    /** An approved settlement offer that still holds (BP-28 step 7). */
    private Optional<SettlementOffer> offer(Loan loan) {
        return offerRepository.findFirstByTenantIdAndLoanIdAndStatusOrderByCreatedAtDesc(loan.getTenantId(), loan.getId(), SettlementOffer.Status.APPROVED)
                .filter(o -> !o.getValidUntil().isBefore(LocalDate.now()));
    }

    @Override
    @Transactional
    public LoanTransactionResponse settle(UUID loanId, RepaymentRequest r, String idempotencyKey, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String key = key(r, idempotencyKey);
        Optional<LoanTransaction> replay = replay(tenantId, key, loanId);
        if (replay.isPresent()) return LoanTransactionResponse.from(replay.get());
        Loan loan = findActive(loanId, ctx);
        checkChannel(r);
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        LocalDate today = LocalDate.now();
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        LoanBook.Settlement s = book.payoff(loan, schedule, v, today);
        Optional<SettlementOffer> offer = r.getChannel() == Channel.REFINANCE ? Optional.empty() : offer(loan);
        BigDecimal discount = offer.map(o -> o.getDiscount().min(s.quote().getPenalties().add(s.quote().getInterest()))).orElse(BigDecimal.ZERO);
        BigDecimal expected = s.quote().getTotal().subtract(discount);
        if (r.getAmount().compareTo(expected) != 0) {
            throw new AfriException("The settlement amount today is " + expected.toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        LoanBook.ChannelLeg leg = book.channel(tenantId, loan.getBranchId(), r.getChannel(), ctx.userId(), true, r.getAmount(), loan.getCurrency());
        // Interest and spread fees of later periods are not charged: lower what is due to what the quote charges
        Map<UUID, BigDecimal[]> waived = new HashMap<>();
        for (LoanInstalment i : schedule) {
            BigDecimal charged = s.interestCharged().getOrDefault(i.getId(), i.getInterestDue());
            BigDecimal interestWaived = i.getInterestDue().subtract(charged).max(BigDecimal.ZERO);
            BigDecimal feeWaived = i.getDueDate().isAfter(today) ? i.feeOutstanding() : BigDecimal.ZERO;
            i.setInterestDue(i.getInterestDue().subtract(interestWaived));
            i.setFeeDue(i.getFeeDue().subtract(feeWaived));
            waived.put(i.getId(), new BigDecimal[]{interestWaived, feeWaived});
        }
        BigDecimal settlementFee = s.quote().getSettlementFee();
        BigDecimal[] written = discount(loan, schedule, discount, today); // [receivable written down, of it in suspense]
        List<LoanAllocation> allocations = book.allocate(schedule, r.getAmount().subtract(settlementFee), v.getAllocationOrder(), today);
        for (LoanAllocation a : allocations) {
            BigDecimal[] w = waived.getOrDefault(a.getInstalmentId(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            a.setInterestWaived(w[0]);
            a.setFeeWaived(w[1]);
        }
        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.EARLY_SETTLEMENT, r.getAmount(), r.getChannel(), today, ctx.userId());
        t.setExternalRef(blankToNull(r.getExternalRef()));
        t.setIdempotencyKey(key);
        t.setNarration("Early settlement; interest not charged " + s.quote().getInterestWaived().toPlainString());
        t = record(loan, v, t, allocations, schedule, leg, settlementFee, s.settlementTax(), "LOAN_SETTLEMENT:", "LOAN_EARLY_SETTLED", "Early settlement", ctx);
        if (offer.isPresent()) {
            // the discounted interest already on the books is written off: Dr suspense (non-accrual part) and expense; Cr interest receivable
            if (written[0].signum() > 0) {
                book.post(loan, "LOAN_SETTLEMENT_DISCOUNT:" + offer.get().getId(), "LOAN_SETTLEMENT_DISCOUNT", "Settlement offer discount on", today, List.of(
                        book.debit(loan, book.gl(v, GlRole.INTEREST_SUSPENSE), written[1]),
                        book.debit(loan, book.gl(v, GlRole.WRITE_OFF_EXPENSE), written[0].subtract(written[1])),
                        book.credit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), written[0])), ctx.userId());
            }
            offer.get().setStatus(SettlementOffer.Status.USED);
            offer.get().setUsedTransactionId(t.getId());
            offerRepository.save(offer.get());
        }
        closeIfPaid(loan, schedule, r.getChannel() == Channel.REFINANCE ? CloseReason.REFINANCED : CloseReason.EARLY_SETTLED, today, ctx);
        return LoanTransactionResponse.from(t);
    }

    @Override
    @Transactional
    public LoanTransactionResponse requestReversal(UUID transactionId, String reason, AuthContext ctx) {
        LoanTransaction t = findTransaction(transactionId, ctx);
        if (t.getType() != LoanTransactionType.REPAYMENT || t.getStatus() != LoanTransactionStatus.POSTED) {
            throw new AfriException("Only a posted repayment can be reversed", ResponseEnum.VALIDATION_ERROR);
        }
        boolean later = transactionRepository.findByLoanIdOrderByCreatedAt(t.getLoanId()).stream()
                .anyMatch(o -> o.getCreatedAt().isAfter(t.getCreatedAt()) && o.getStatus() != LoanTransactionStatus.REVERSED
                        && (o.getType() == LoanTransactionType.REPAYMENT || o.getType() == LoanTransactionType.EARLY_SETTLEMENT));
        if (later) {
            throw new AfriException("Later payments were allocated after this one; reverse them first", ResponseEnum.VALIDATION_ERROR);
        }
        t.setStatus(LoanTransactionStatus.REVERSAL_PENDING);
        t.setReversalRequestedBy(ctx.userId());
        t.setReversalReason(reason.trim());
        return LoanTransactionResponse.from(transactionRepository.save(t));
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanTransactionResponse> getPendingReversals(AuthContext ctx) {
        return transactionRepository.findByTenantIdAndStatus(requireTenant(ctx), LoanTransactionStatus.REVERSAL_PENDING).stream()
                .map(LoanTransactionResponse::from).toList();
    }

    @Override
    @Transactional
    public LoanTransactionResponse approveReversal(UUID transactionId, AuthContext ctx) {
        LoanTransaction t = findTransaction(transactionId, ctx);
        if (t.getStatus() != LoanTransactionStatus.REVERSAL_PENDING) {
            throw new AfriException(t.getTransactionNo() + " has no reversal waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(t.getReversalRequestedBy(), ctx.userId());
        Loan loan = loanRepository.findById(t.getLoanId()).orElseThrow();
        LocalDate today = LocalDate.now();
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        List<LoanAllocation> undone = allocationRepository.findByTransactionId(t.getId());
        boolean remeasure = loan.getStatus() == LoanStatus.CLOSED || paidAhead(schedule, undone, t.getBusinessDate());
        book.unwind(schedule, undone, today);
        instalmentRepository.saveAll(schedule);
        if (t.getChannel() == Channel.CASH) {
            tellerCash.reverse(loan.getTenantId(), t.getId().toString(), ctx.userId());
        }
        UUID journal = postingService.reverse(loan.getTenantId(), t.getJournalEntryId(), "LOAN_REVERSAL:" + t.getId(), today, t.getReversalReason(),
                ctx.userId()).getId();
        LoanTransaction reversal = book.newTransaction(loan, LoanTransactionType.REVERSAL, t.getAmount(), t.getChannel(), today, ctx.userId());
        reversal.setReversalOfId(t.getId());
        reversal.setJournalEntryId(journal);
        reversal.setPrincipalPart(t.getPrincipalPart().negate());
        reversal.setInterestPart(t.getInterestPart().negate());
        reversal.setFeePart(t.getFeePart().negate());
        reversal.setPenaltyPart(t.getPenaltyPart().negate());
        reversal.setNarration("Reversal of " + t.getTransactionNo() + ": " + t.getReversalReason());
        transactionRepository.save(reversal);
        t.setStatus(LoanTransactionStatus.REVERSED);
        t.setReversedBy(ctx.userId());
        t.setReversedAt(LocalDateTime.now());
        transactionRepository.save(t);
        if (loan.getStatus() == LoanStatus.CLOSED) {
            loan.setStatus(LoanStatus.ACTIVE); // the payment that closed it no longer counts
            loan.setClosedOn(null);
            loan.setCloseReason(null);
        }
        if (remeasure) { // the instalments it paid early (or the closure it caused) are expected again: so are their deferred fees
            book.remeasureDeferred(loan, schedule, productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId()), today,
                    "LOAN_EIR_REMEASURED:" + reversal.getId(), ctx.userId());
            instalmentRepository.saveAll(schedule);
        }
        loan.setDpd(LoanBook.dpd(schedule, today));
        loanRepository.save(loan);
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.REPAYMENT_REVERSED, loan.getTenantId(), loan.getId(), loan.getLoanNo(),
                loan.getCustomerId(), t.getAmount(), ctx.userId()));
        log.info("Repayment {} on {} reversed, approved by {}", t.getTransactionNo(), loan.getLoanNo(), ctx.userId());
        return LoanTransactionResponse.from(t);
    }

    @Override
    @Transactional
    public LoanTransactionResponse rejectReversal(UUID transactionId, String comment, AuthContext ctx) {
        LoanTransaction t = findTransaction(transactionId, ctx);
        if (t.getStatus() != LoanTransactionStatus.REVERSAL_PENDING) {
            throw new AfriException(t.getTransactionNo() + " has no reversal waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(t.getReversalRequestedBy(), ctx.userId());
        t.setStatus(LoanTransactionStatus.POSTED);
        t.setReversalReason("Reversal rejected: " + (comment == null ? "" : comment.trim()));
        t.setReversalRequestedBy(null);
        return LoanTransactionResponse.from(transactionRepository.save(t));
    }

    /**
     * Saves the payment with its allocations and posts: Dr channel; Cr penalty income, fee income, interest receivable
     * (interest already due) or interest income (paid in advance), loan portfolio (BP-23 step 7).
     */
    private LoanTransaction record(Loan loan, VersionResponse v, LoanTransaction t, List<LoanAllocation> allocations, List<LoanInstalment> schedule,
                                   LoanBook.ChannelLeg leg, BigDecimal extraFee, BigDecimal extraTax, String eventPrefix, String eventType, String description, AuthContext ctx) {
        BigDecimal principal = BigDecimal.ZERO, interest = BigDecimal.ZERO, beforeDue = BigDecimal.ZERO, fee = extraFee, penalty = BigDecimal.ZERO,
                fromSuspense = BigDecimal.ZERO;
        for (LoanAllocation a : allocations) {
            if (a.getInterestFromSuspense() != null) fromSuspense = fromSuspense.add(a.getInterestFromSuspense());
            principal = principal.add(a.getPrincipal());
            interest = interest.add(a.getInterest());
            beforeDue = beforeDue.add(a.getInterestBeforeDue());
            fee = fee.add(a.getFee());
            penalty = penalty.add(a.getPenalty());
        }
        t.setPrincipalPart(principal);
        t.setInterestPart(interest);
        t.setFeePart(fee);
        t.setPenaltyPart(penalty);
        t = transactionRepository.save(t);
        for (LoanAllocation a : allocations) {
            a.setTransactionId(t.getId());
            allocationRepository.save(a);
        }
        instalmentRepository.saveAll(schedule);
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(book.channelLine(loan, leg, t.getAmount(), true));
        lines.add(book.credit(loan, book.penaltyAccount(v), penalty)); // Islamic: the charity fund (BP-67)
        if (fee.subtract(extraTax).signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.FEE_INCOME), fee.subtract(extraTax)));
        if (extraTax.signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.TAX_PAYABLE), extraTax).withTaxBase(extraFee.subtract(extraTax)));
        lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), interest.subtract(beforeDue)));
        lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_INCOME), beforeDue));
        lines.add(book.credit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), principal));
        if (fromSuspense.signum() > 0) { // interest held in suspense is income once paid (BP-27)
            lines.add(book.debit(loan, book.gl(v, GlRole.INTEREST_SUSPENSE), fromSuspense));
            lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_INCOME), fromSuspense));
        }
        t.setJournalEntryId(book.post(loan, eventPrefix + t.getId(), eventType, description, t.getBusinessDate(), lines, ctx.userId()));
        t = transactionRepository.save(t);
        book.recordCash(loan.getTenantId(), leg, true, t.getAmount(), t, ctx.userId());
        book.syncDeferredProfit(loan, v, schedule, t.getBusinessDate(), ctx.userId()); // Murabaha profit paid early is earned now
        loan.setDpd(LoanBook.dpd(schedule, t.getBusinessDate()));
        loanRepository.save(loan);
        return t;
    }

    /**
     * Applies a settlement discount to what is owed: penalties first (oldest first; never on the books), then interest
     * charged (newest first), writing the recognised part off the receivable. Returns {written down, of it suspended}.
     */
    private static BigDecimal[] discount(Loan loan, List<LoanInstalment> schedule, BigDecimal amount, LocalDate today) {
        BigDecimal left = amount, written = BigDecimal.ZERO, suspended = BigDecimal.ZERO;
        for (LoanInstalment i : schedule) {
            if (left.signum() <= 0) break;
            BigDecimal cut = left.min(i.penaltyOutstanding());
            i.setPenaltyDue(i.getPenaltyDue().subtract(cut));
            left = left.subtract(cut);
        }
        // interest still charged (later periods were already lowered to what the quote charges), newest first
        List<LoanInstalment> due = new ArrayList<>(schedule);
        Collections.reverse(due);
        for (LoanInstalment i : due) {
            if (left.signum() <= 0) break;
            BigDecimal cut = left.min(i.interestOutstanding());
            if (cut.signum() <= 0) continue;
            i.setInterestDue(i.getInterestDue().subtract(cut));
            BigDecimal off = cut.min(i.getInterestRecognised()), offSuspended = off.min(i.getInterestSuspended());
            i.setInterestRecognised(i.getInterestRecognised().subtract(off));
            i.setInterestSuspended(i.getInterestSuspended().subtract(offSuspended));
            written = written.add(off);
            suspended = suspended.add(offSuspended);
            left = left.subtract(cut);
        }
        return new BigDecimal[]{written, suspended};
    }

    /** The payment went to principal or interest of an instalment not yet due (BP-55: the expected cash flows changed). */
    private static boolean paidAhead(List<LoanInstalment> schedule, List<LoanAllocation> allocations, LocalDate paidOn) {
        Map<UUID, LoanInstalment> byId = new HashMap<>();
        schedule.forEach(i -> byId.put(i.getId(), i));
        return allocations.stream().anyMatch(a -> {
            LoanInstalment i = byId.get(a.getInstalmentId());
            return i != null && i.getDueDate().isAfter(paidOn) && (positive(a.getPrincipal()) || positive(a.getInterest()));
        });
    }

    private static boolean positive(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    private boolean closeIfPaid(Loan loan, List<LoanInstalment> schedule, CloseReason reason, LocalDate today, AuthContext ctx) {
        if (schedule.stream().anyMatch(i -> i.totalOutstanding().signum() > 0)) return false;
        // repaid early: the deferred fees not yet released become income now (BP-55)
        BigDecimal remaining = loan.getDeferredFees().subtract(loan.getDeferredReleased());
        if (remaining.signum() > 0) {
            book.releaseDeferred(loan, productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId()), remaining, "LOAN_EIR_CLOSE:" + loan.getId(),
                    "Deferred fees released on closure of", today, ctx.userId());
            schedule.forEach(i -> i.setFeeAmortised(i.getFeeAmortisation()));
            instalmentRepository.saveAll(schedule);
        }
        loan.setStatus(LoanStatus.CLOSED);
        loan.setCloseReason(reason);
        loan.setClosedOn(today);
        loan.setDpd(0);
        loanRepository.save(loan);
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_CLOSED, loan.getTenantId(), loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                null, ctx.userId()));
        log.info("Loan {} closed ({})", loan.getLoanNo(), reason);
        return true;
    }

    private static void checkChannel(RepaymentRequest r) {
        if (r.getChannel() == null) throw new AfriException("Give the channel", ResponseEnum.VALIDATION_ERROR);
        if (r.getChannel() != Channel.CASH && (r.getExternalRef() == null || r.getExternalRef().isBlank())) {
            throw new AfriException("Give the " + r.getChannel() + " reference", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static String key(RepaymentRequest r, String header) {
        if (header != null && !header.isBlank()) return header.trim();
        if (r.getExternalRef() != null && !r.getExternalRef().isBlank()) return r.getChannel() + ":" + r.getExternalRef().trim();
        return null;
    }

    private Optional<LoanTransaction> replay(UUID tenantId, String key, UUID loanId) {
        if (key == null) return Optional.empty();
        Optional<LoanTransaction> existing = transactionRepository.findByTenantIdAndIdempotencyKey(tenantId, key);
        if (existing.isPresent() && !existing.get().getLoanId().equals(loanId)) {
            throw new AfriException("This idempotency key was used for another loan", ResponseEnum.VALIDATION_ERROR);
        }
        return existing;
    }

    private Loan find(UUID loanId, AuthContext ctx) {
        return loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
    }

    private Loan findActive(UUID loanId, AuthContext ctx) {
        Loan loan = find(loanId, ctx);
        if (loan.getStatus() != LoanStatus.ACTIVE) {
            throw new AfriException(loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        return loan;
    }

    private LoanTransaction findTransaction(UUID id, AuthContext ctx) {
        return transactionRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Loan transaction not found", ResponseEnum.NOT_FOUND));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
