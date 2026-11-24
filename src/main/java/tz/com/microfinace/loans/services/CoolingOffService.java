package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.FeeChargeTime;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

/**
 * Cooling-off (BP-65): within the period set in the lending rules the borrower may cancel the loan without penalty,
 * returning the principal plus simple interest for the days they had it. Fees taken at payout are refunded (the tax on
 * them is not: it has gone to the revenue authority), so the borrower returns that much less.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CoolingOffService {
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final LoanApplicationRepository applicationRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    private final ApplicationEventPublisher eventPublisher;

    public record Quote(UUID loanId, String loanNo, LocalDate coolingOffUntil, boolean open, String refusal, BigDecimal principal, long days,
                        BigDecimal interest, BigDecimal feesRefunded, BigDecimal total, BigDecimal refinancePayoff, String note) {
    }

    @Transactional(readOnly = true)
    public Quote quote(UUID loanId, AuthContext ctx) {
        return quote(find(loanId, ctx), LocalDate.now());
    }

    Quote quote(Loan loan, LocalDate today) {
        String refusal = refusal(loan, today);
        long days = Math.max(1, ChronoUnit.DAYS.between(loan.getDisbursedOn(), today)); // at least a day's interest
        // Islamic financing (BP-67): nothing is charged for time, so cancelling repays the cost only
        boolean islamic = LoanBook.islamic(productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId())) != null;
        BigDecimal interest = islamic ? BigDecimal.ZERO : round(loan, loan.getPrincipal().multiply(loan.getRate()).multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(36500), MathContext.DECIMAL64));
        BigDecimal fees = feeBase(loan);
        BigDecimal total = loan.getPrincipal().add(interest).subtract(fees);
        // a top-up: cancelling the agreement repays all of it, including what paid off the old loan, which stays settled
        LoanApplication a = loan.getApplicationId() == null ? null : applicationRepository.findById(loan.getApplicationId()).orElse(null);
        BigDecimal payoff = null;
        String note = null;
        if (a != null && a.getRefinancesLoanId() != null) {
            payoff = transactionRepository.findByLoanIdOrderByCreatedAt(a.getRefinancesLoanId()).stream()
                    .filter(t -> t.getChannel() == Channel.REFINANCE && t.getStatus() != LoanTransactionStatus.REVERSED)
                    .map(LoanTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            String oldNo = loanRepository.findById(a.getRefinancesLoanId()).map(Loan::getLoanNo).orElse("the refinanced loan");
            note = "This top-up paid off " + oldNo + " (" + loan.getCurrency() + " " + String.format("%,.2f", payoff) + "). Cancelling repays the whole top-up, "
                    + "that amount included; " + oldNo + " stays settled.";
        }
        return new Quote(loan.getId(), loan.getLoanNo(), loan.getCoolingOffUntil(), refusal == null, refusal, loan.getPrincipal(), days, interest, fees, total,
                payoff, note);
    }

    /**
     * Dr channel (what the borrower returns); Dr fee income and deferred fees (the refund); Cr loan portfolio; Cr
     * interest receivable (what end of day accrued) and interest income for the rest.
     */
    @Transactional
    public LoanTransactionResponse cancel(UUID loanId, RepaymentRequest r, AuthContext ctx) {
        Loan loan = find(loanId, ctx);
        LocalDate today = LocalDate.now();
        Quote q = quote(loan, today);
        if (!q.open()) throw new AfriException(q.refusal(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.getChannel() == null || r.getAmount() == null) throw new AfriException("Give the amount and channel", ResponseEnum.VALIDATION_ERROR);
        if (r.getChannel() == Channel.REFINANCE || r.getChannel() == Channel.SAVINGS_OFFSET) {
            throw new AfriException("The borrower returns the money in cash, by bank or mobile money", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.getChannel() != Channel.CASH && (r.getExternalRef() == null || r.getExternalRef().isBlank())) {
            throw new AfriException("Give the " + r.getChannel() + " reference", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.getAmount().compareTo(q.total()) != 0) {
            throw new AfriException("To cancel today the borrower returns " + q.total().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        BigDecimal recognised = schedule.stream().map(LoanInstalment::getInterestRecognised).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal deferredLeft = loan.getDeferredFees().subtract(loan.getDeferredReleased());
        BigDecimal feeIncome = q.feesRefunded().subtract(deferredLeft); // fees taken to income at payout, and deferred fees released since

        LoanBook.ChannelLeg leg = book.channel(loan.getTenantId(), loan.getBranchId(), r.getChannel(), ctx.userId(), true, r.getAmount(), loan.getCurrency());
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(book.channelLine(loan, leg, r.getAmount(), true));
        if (feeIncome.signum() > 0) lines.add(book.debit(loan, book.gl(v, GlRole.FEE_INCOME), feeIncome));
        if (deferredLeft.signum() > 0) lines.add(book.debit(loan, book.deferredFeeAccount(v), deferredLeft));
        lines.add(book.credit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), loan.getPrincipal()));
        if (recognised.signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), recognised));
        BigDecimal rest = q.interest().subtract(recognised);
        if (rest.signum() > 0) lines.add(book.credit(loan, book.gl(v, GlRole.INTEREST_INCOME), rest));
        if (rest.signum() < 0) lines.add(book.debit(loan, book.gl(v, GlRole.INTEREST_INCOME), rest.negate()));

        LoanTransaction t = book.newTransaction(loan, LoanTransactionType.COOLING_OFF_CANCELLATION, r.getAmount(), r.getChannel(), today, ctx.userId());
        t.setPrincipalPart(loan.getPrincipal());
        t.setInterestPart(q.interest());
        t.setFeePart(q.feesRefunded().negate());
        t.setExternalRef(r.getExternalRef() == null || r.getExternalRef().isBlank() ? null : r.getExternalRef().trim());
        t.setIdempotencyKey("COOLING_OFF:" + loan.getId()); // a loan is cancelled once
        t.setNarration("Cancelled in the cooling-off period" + (r.getNarration() == null ? "" : ": " + r.getNarration().trim()));
        t = transactionRepository.save(t);
        t.setJournalEntryId(book.post(loan, "LOAN_COOLING_OFF:" + loan.getId(), "LOAN_CANCELLED_COOLING_OFF", "Cooling-off cancellation of", today, lines,
                ctx.userId()));
        transactionRepository.save(t);
        book.recordCash(loan.getTenantId(), leg, true, r.getAmount(), t, ctx.userId());

        for (LoanInstalment i : schedule) { // nothing is owed any more
            i.setPrincipalDue(BigDecimal.ZERO);
            i.setInterestDue(BigDecimal.ZERO);
            i.setFeeDue(BigDecimal.ZERO);
            i.setPenaltyDue(BigDecimal.ZERO);
            i.setInterestRecognised(BigDecimal.ZERO);
            i.setInterestSuspended(BigDecimal.ZERO);
            i.setFeeAmortisation(BigDecimal.ZERO);
            i.setFeeAmortised(BigDecimal.ZERO);
            i.setStatus(InstalmentStatus.PAID);
            i.setPaidOn(today);
        }
        instalmentRepository.saveAll(schedule);
        loan.setDeferredReleased(loan.getDeferredFees());
        loan.setStatus(LoanStatus.CLOSED);
        loan.setCloseReason(CloseReason.CANCELLED_COOLING_OFF);
        loan.setClosedOn(today);
        loan.setDpd(0);
        loanRepository.save(loan);
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_CANCELLED_COOLING_OFF, loan.getTenantId(), loan.getId(), loan.getLoanNo(),
                loan.getCustomerId(), loan.getPrincipal(), ctx.userId()));
        log.info("Loan {} cancelled in the cooling-off period; {} returned", loan.getLoanNo(), r.getAmount());
        return LoanTransactionResponse.from(t);
    }

    private String refusal(Loan loan, LocalDate today) {
        if (loan.getStatus() != LoanStatus.ACTIVE) return "The loan is " + loan.getStatus();
        if (loan.getCoolingOffUntil() == null) return "The loan has no cooling-off period";
        if (today.isAfter(loan.getCoolingOffUntil())) return "The cooling-off period ended on " + loan.getCoolingOffUntil();
        boolean repaid = transactionRepository.findByLoanIdOrderByCreatedAt(loan.getId()).stream()
                .anyMatch(t -> t.getType() != LoanTransactionType.DISBURSEMENT && t.getStatus() != LoanTransactionStatus.REVERSED);
        if (repaid) return "Payments were made on the loan; settle it early instead";
        return null;
    }

    /** The fees taken at payout, before tax: recomputed from the application as it was paid out. */
    private BigDecimal feeBase(Loan loan) {
        LoanApplication a = applicationRepository.findById(loan.getApplicationId()).orElse(null);
        if (a == null) return BigDecimal.ZERO; // migrated loans have no application: nothing to refund
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        ScheduleCalculator.Schedule s = LoanApplicationServiceImpl.schedule(a, v, loan.getDisbursedOn());
        return s.feeCharges().stream().filter(c -> c.chargeTime() == FeeChargeTime.UPFRONT || c.chargeTime() == FeeChargeTime.DEDUCTED_AT_DISBURSEMENT)
                .map(ScheduleCalculator.FeeCharge::base).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal round(Loan loan, BigDecimal x) {
        return LoanBook.round(x, loan.getCurrency());
    }

    private Loan find(UUID loanId, AuthContext ctx) {
        return loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
    }
}
