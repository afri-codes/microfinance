package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.loans.repositories.LoanWriteOffRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Write-off and post-write-off recovery (BP-30, FR-COL-08). A recovery officer recommends; approvers sign off one by
 * one, more of them for larger amounts, never the recommender and never the same person twice. The last approval
 * writes the loan off: Dr loan-loss allowance (expense for any part the allowance does not hold), Cr portfolio; the
 * suspended interest is reversed and the rest of the receivable expensed. Later receipts are recovery income.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanWriteOffService {
    private final LoanWriteOffRepository writeOffRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    private final LedgerBalances ledgerBalances;
    private final ApplicationEventPublisher eventPublisher;

    /** Principal from which 2 and 3 approvers are needed (BP-30 step 3, authority limits). */
    @Value("${loans.writeoff.two-approvers-from:1000000}")
    BigDecimal twoApproversFrom = new BigDecimal("1000000");
    @Value("${loans.writeoff.three-approvers-from:10000000}")
    BigDecimal threeApproversFrom = new BigDecimal("10000000");
    @Value("${loans.writeoff.candidate-dpd:180}")
    int candidateDpd = 180;

    public record Candidate(UUID loanId, String loanNo, UUID customerId, UUID branchId, int dpd, BigDecimal principal, BigDecimal interest, BigDecimal interestSuspended) {
    }

    public record WriteOffRequest(String reason, String recoveryHistory) {
    }

    /** Active loans past the write-off threshold without a pending recommendation (BP-30 step 1). */
    @Transactional(readOnly = true)
    public List<Candidate> candidates(Integer minDpd, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        int dpd = minDpd == null ? candidateDpd : minDpd;
        List<Candidate> out = new ArrayList<>();
        for (Loan l : loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE)) {
            if (l.getDpd() < dpd) continue;
            if (writeOffRepository.findFirstByTenantIdAndLoanIdAndStatusIn(tenantId, l.getId(), EnumSet.of(LoanWriteOff.Status.PENDING)).isPresent()) continue;
            List<LoanInstalment> s = instalmentRepository.findByLoanIdOrderByNumber(l.getId());
            out.add(new Candidate(l.getId(), l.getLoanNo(), l.getCustomerId(), l.getBranchId(), l.getDpd(), sum(s, LoanInstalment::principalOutstanding),
                    sum(s, LoanInstalment::getInterestRecognised), sum(s, i -> nz(i.getInterestSuspended()))));
        }
        out.sort(Comparator.comparingInt(Candidate::dpd).reversed());
        return out;
    }

    @Transactional
    public LoanWriteOff recommend(UUID loanId, WriteOffRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Loan loan = loanRepository.findByIdAndTenantId(loanId, tenantId).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the reason for the write-off", ResponseEnum.VALIDATION_ERROR);
        if (writeOffRepository.findFirstByTenantIdAndLoanIdAndStatusIn(tenantId, loanId, EnumSet.of(LoanWriteOff.Status.PENDING)).isPresent()) {
            throw new AfriException("A write-off of " + loan.getLoanNo() + " is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        List<LoanInstalment> s = instalmentRepository.findByLoanIdOrderByNumber(loanId);
        LoanWriteOff w = new LoanWriteOff();
        w.setTenantId(tenantId);
        w.setLoanId(loanId);
        w.setLoanNo(loan.getLoanNo());
        w.setDpd(loan.getDpd());
        w.setAmountPrincipal(sum(s, LoanInstalment::principalOutstanding));
        w.setAmountInterest(sum(s, LoanInstalment::getInterestRecognised));
        w.setInterestSuspended(sum(s, i -> nz(i.getInterestSuspended())));
        w.setAmountPenalties(sum(s, LoanInstalment::penaltyOutstanding));
        w.setReason(r.reason().trim());
        w.setRecoveryHistory(r.recoveryHistory() == null || r.recoveryHistory().isBlank() ? null : r.recoveryHistory().trim());
        w.setApprovalsRequired(w.getAmountPrincipal().compareTo(threeApproversFrom) >= 0 ? 3 : w.getAmountPrincipal().compareTo(twoApproversFrom) >= 0 ? 2 : 1);
        w.setCreatedBy(ctx.userId());
        return writeOffRepository.save(w);
    }

    @Transactional(readOnly = true)
    public List<LoanWriteOff> pending(AuthContext ctx) {
        return writeOffRepository.findByTenantIdAndStatusOrderByCreatedAt(requireTenant(ctx), LoanWriteOff.Status.PENDING);
    }

    /** One approval; the last one needed writes the loan off. */
    @Transactional
    public LoanWriteOff approve(UUID writeOffId, String comment, AuthContext ctx) {
        LoanWriteOff w = pendingOne(writeOffId, ctx);
        AccessChangeRequest.requireDifferent(w.getCreatedBy(), ctx.userId());
        if (w.getApprovers().contains(ctx.userId())) throw new AfriException("You already approved this write-off; another approver is needed", ResponseEnum.FORBIDDEN);
        w.getApprovers().add(ctx.userId());
        if (w.getApprovers().size() < w.getApprovalsRequired()) {
            log.info("Write-off of {}: {} of {} approvals", w.getLoanNo(), w.getApprovers().size(), w.getApprovalsRequired());
            return writeOffRepository.save(w);
        }
        writeOff(w, ctx.userId());
        w.setDecisionComment(comment == null || comment.isBlank() ? null : comment.trim());
        return writeOffRepository.save(w);
    }

    @Transactional
    public LoanWriteOff reject(UUID writeOffId, String reason, AuthContext ctx) {
        LoanWriteOff w = pendingOne(writeOffId, ctx);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        w.setStatus(LoanWriteOff.Status.REJECTED);
        w.setDecisionComment(reason.trim());
        w.setDecidedAt(LocalDateTime.now());
        return writeOffRepository.save(w);
    }

    /** Money received on a written-off loan (BP-30 step 6): Dr channel; Cr recovery income. Exactly once per key. */
    @Transactional
    public LoanTransaction recover(UUID loanId, RepaymentRequest r, String idempotencyKey, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Loan loan = loanRepository.findByIdAndTenantId(loanId, tenantId).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.WRITTEN_OFF) throw new AfriException("Recoveries are for written-off loans; repay an active loan instead", ResponseEnum.VALIDATION_ERROR);
        String key = idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey : r.getExternalRef() == null ? null : r.getChannel() + ":" + r.getExternalRef();
        if (key != null) {
            Optional<LoanTransaction> earlier = transactionRepository.findByTenantIdAndIdempotencyKey(tenantId, key);
            if (earlier.isPresent()) return earlier.get();
        }
        LoanWriteOff w = writeOffRepository.findFirstByTenantIdAndLoanIdAndStatusIn(tenantId, loanId, EnumSet.of(LoanWriteOff.Status.WRITTEN_OFF)).orElseThrow();
        BigDecimal stillOwed = w.getAmountPrincipal().add(w.getAmountInterest()).add(w.getAmountPenalties()).subtract(w.getRecoveredAmount());
        if (r.getAmount().compareTo(stillOwed) > 0) {
            throw new AfriException("Only " + stillOwed.toPlainString() + " is still owed on the written-off loan", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        LoanBook.ChannelLeg leg = book.channel(tenantId, loan.getBranchId(), r.getChannel(), ctx.userId(), true, r.getAmount(), loan.getCurrency());
        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.RECOVERY, r.getAmount(), r.getChannel(), today, ctx.userId());
        t.setIdempotencyKey(key);
        t.setExternalRef(r.getExternalRef());
        t.setNarration("Recovery on written-off " + loan.getLoanNo());
        t = transactionRepository.save(t);
        t.setJournalEntryId(book.post(loan, "LOAN_RECOVERY:" + t.getId(), "LOAN_RECOVERY", "Recovery on written-off loan", today,
                List.of(book.channelLine(loan, leg, r.getAmount(), true), book.credit(loan, RECOVERY_INCOME, r.getAmount())), ctx.userId()));
        t = transactionRepository.save(t);
        book.recordCash(tenantId, leg, true, r.getAmount(), t, ctx.userId());
        w.setRecoveredAmount(w.getRecoveredAmount().add(r.getAmount()));
        writeOffRepository.save(w);
        return t;
    }

    static final String RECOVERY_INCOME = "4400";

    private void writeOff(LoanWriteOff w, UUID actorId) {
        Loan loan = loanRepository.findById(w.getLoanId()).orElseThrow();
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        LocalDate today = LocalDate.now();
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        // figures as they stand today (they may have moved since the recommendation)
        BigDecimal principal = sum(schedule, LoanInstalment::principalOutstanding), interest = sum(schedule, LoanInstalment::getInterestRecognised),
                suspended = sum(schedule, i -> nz(i.getInterestSuspended()));
        String allowance = book.gl(v, GlRole.LOAN_LOSS_PROVISION);
        BigDecimal held = ledgerBalances.balanceByBranch(loan.getTenantId(), allowance, Book.IFRS).getOrDefault(loan.getBranchId(), BigDecimal.ZERO).negate().max(BigDecimal.ZERO);
        BigDecimal fromAllowance = principal.min(held), expensed = principal.subtract(fromAllowance).add(interest.subtract(suspended));
        // deferred fees not yet released are income now (BP-55: on write-off the remaining balance is released)
        BigDecimal deferred = nz(loan.getDeferredFees()).subtract(nz(loan.getDeferredReleased()));
        if (deferred.signum() > 0) book.releaseDeferred(loan, v, deferred, "LOAN_EIR_WRITEOFF:" + loan.getId(), "Deferred fees released on write-off of", today, actorId);
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(book.debit(loan, allowance, fromAllowance));
        lines.add(book.debit(loan, book.gl(v, GlRole.WRITE_OFF_EXPENSE), expensed));
        lines.add(book.debit(loan, book.gl(v, GlRole.INTEREST_SUSPENSE), suspended));
        lines.add(book.credit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), principal));
        lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), interest));
        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.WRITE_OFF, principal.add(interest), null, today, actorId);
        t.setPrincipalPart(principal);
        t.setInterestPart(interest);
        t.setNarration("Written off: " + w.getReason());
        t = transactionRepository.save(t);
        t.setJournalEntryId(book.post(loan, "LOAN_WRITTEN_OFF:" + loan.getId(), "LOAN_WRITTEN_OFF", "Write-off of", today, lines, actorId));
        transactionRepository.save(t);
        // the schedule is kept as the memo of what is owed; nothing on it is receivable on the books any more
        schedule.forEach(i -> {
            i.setInterestRecognised(BigDecimal.ZERO);
            i.setInterestSuspended(BigDecimal.ZERO);
        });
        instalmentRepository.saveAll(schedule);
        loan.setStatus(LoanStatus.WRITTEN_OFF);
        loan.setClosedOn(today);
        loanRepository.save(loan);
        w.setAmountPrincipal(principal);
        w.setAmountInterest(interest);
        w.setInterestSuspended(suspended);
        w.setStatus(LoanWriteOff.Status.WRITTEN_OFF);
        w.setWrittenOffOn(today);
        w.setDecidedAt(LocalDateTime.now());
        w.setJournalEntryId(t.getJournalEntryId());
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_WRITTEN_OFF, loan.getTenantId(), loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                principal, actorId));
        log.warn("LOAN_WRITTEN_OFF {}: principal {}, interest {} ({} suspended), {} from the allowance", loan.getLoanNo(), principal, interest, suspended, fromAllowance);
    }

    private LoanWriteOff pendingOne(UUID id, AuthContext ctx) {
        LoanWriteOff w = writeOffRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Write-off not found", ResponseEnum.NOT_FOUND));
        if (w.getStatus() != LoanWriteOff.Status.PENDING) throw new AfriException("The write-off is " + w.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return w;
    }

    private static BigDecimal sum(List<LoanInstalment> s, java.util.function.Function<LoanInstalment, BigDecimal> f) {
        return s.stream().map(f).map(LoanWriteOffService::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
