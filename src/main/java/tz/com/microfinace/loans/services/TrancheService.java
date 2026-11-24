package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.*;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ProductServiceImpl;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Loans paid out in tranches (BP-22). Before the payout is requested, the officer sets the first tranche (below the
 * approved amount, for products that allow tranches); the loan is created for that tranche. Each later tranche is
 * requested with the condition it met and paid on a second person's approval, up to the approved amount, while the
 * loan is current: Dr loan portfolio, Cr the payout channel; the tranche is spread over the instalments not yet due,
 * whose principal and interest are recalculated (the previous schedule is kept as a version).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrancheService {
    static final Set<Channel> CHANNELS = EnumSet.of(Channel.CASH, Channel.BANK, Channel.MOBILE_MONEY);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LoanApplicationRepository applicationRepository;
    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanTransactionRepository transactionRepository;
    private final LoanScheduleVersionRepository versionRepository;
    private final LoanTrancheRepository trancheRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    @Autowired(required = false)
    private DueDates dueDates;

    public record PlanRequest(BigDecimal firstTrancheAmount) {
    }

    public record TrancheRequest(BigDecimal amount, Channel channel, String reference, String conditionMet, UUID evidenceFileId) {
    }

    public record TrancheView(BigDecimal approved, BigDecimal disbursed, BigDecimal undrawn, List<LoanTranche> tranches) {
    }

    /** Before the payout is requested: the first tranche, or null to pay the whole amount at once. */
    @Transactional
    public LoanApplication plan(UUID applicationId, PlanRequest r, AuthContext ctx) {
        LoanApplication a = applicationRepository.findByIdAndTenantId(applicationId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
        if (a.getStatus() != ApplicationStatus.APPROVED && a.getStatus() != ApplicationStatus.ACCEPTED) {
            throw new AfriException("Tranches are planned between approval and the payout request; the application is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal first = r == null ? null : r.firstTrancheAmount();
        if (first != null) {
            VersionResponse v = productCatalog.getVersion(a.getTenantId(), a.getProductVersionId());
            if (!Boolean.TRUE.equals(v.getLoanTerms().getTranchesAllowed())) throw new AfriException(v.getProductName() + " is paid out at once", ResponseEnum.VALIDATION_ERROR);
            if (a.getRefinancesLoanId() != null) throw new AfriException("A top-up pays off the old loan at once; it is not paid in tranches", ResponseEnum.VALIDATION_ERROR);
            if (first.signum() <= 0 || first.compareTo(a.getAmount()) >= 0) {
                throw new AfriException("The first tranche is more than 0 and less than the approved " + a.getAmount().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            }
        }
        a.setFirstTrancheAmount(first);
        return applicationRepository.save(a);
    }

    @Transactional
    public LoanTranche request(UUID loanId, TrancheRequest r, AuthContext ctx) {
        Loan loan = active(loanId, ctx);
        LoanApplication a = application(loan);
        if (a.getFirstTrancheAmount() == null) throw new AfriException("Loan " + loan.getLoanNo() + " was paid out in full", ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || r.channel() == null || r.conditionMet() == null || r.conditionMet().isBlank()) {
            throw new AfriException("Give the amount, the payout channel and the condition this tranche met", ResponseEnum.VALIDATION_ERROR);
        }
        if (!CHANNELS.contains(r.channel())) throw new AfriException("A tranche is paid in cash, by bank or by mobile money", ResponseEnum.VALIDATION_ERROR);
        if (r.channel() != Channel.CASH && (r.reference() == null || r.reference().isBlank())) throw new AfriException("Give the " + r.channel() + " reference", ResponseEnum.VALIDATION_ERROR);
        List<LoanTranche> all = trancheRepository.findByLoanIdOrderByNumber(loan.getId());
        if (all.stream().anyMatch(t -> t.getStatus() == LoanTranche.Status.REQUESTED)) throw new AfriException("A tranche is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        BigDecimal undrawn = a.getAmount().subtract(loan.getPrincipal());
        if (r.amount().compareTo(undrawn) > 0) throw new AfriException("Only " + undrawn.toPlainString() + " of the approved amount is left to pay out", ResponseEnum.VALIDATION_ERROR);
        LoanTranche t = new LoanTranche();
        t.setTenantId(loan.getTenantId());
        t.setLoanId(loan.getId());
        t.setNumber(all.size() + 2); // the first tranche was the payout itself
        t.setAmount(r.amount());
        t.setChannel(r.channel());
        t.setReference(r.reference() == null || r.reference().isBlank() ? null : r.reference().trim());
        t.setConditionMet(r.conditionMet().trim());
        t.setEvidenceFileId(r.evidenceFileId());
        t.setRequestedBy(ctx.userId());
        t.setCreatedBy(ctx.userId());
        return trancheRepository.save(t);
    }

    /** By someone other than who asked: paid out and spread over the instalments not yet due. */
    @Transactional
    public LoanTranche decide(UUID trancheId, boolean approve, String comment, AuthContext ctx) {
        LoanTranche t = trancheRepository.findByIdAndTenantId(trancheId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Tranche not found", ResponseEnum.NOT_FOUND));
        if (t.getStatus() != LoanTranche.Status.REQUESTED) throw new AfriException("The tranche is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(t.getRequestedBy(), ctx.userId());
        t.setDecidedBy(ctx.userId());
        t.setComment(comment == null || comment.isBlank() ? null : comment.trim());
        if (!approve) {
            if (t.getComment() == null) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
            t.setStatus(LoanTranche.Status.REJECTED);
            return trancheRepository.save(t);
        }
        Loan loan = active(t.getLoanId(), ctx);
        if (loan.getDpd() > 0) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getDpd() + " days in arrears: no further tranche until it is current", ResponseEnum.VALIDATION_ERROR);
        LoanApplication a = application(loan);
        if (t.getAmount().compareTo(a.getAmount().subtract(loan.getPrincipal())) > 0) throw new AfriException("The tranche is more than the approved amount still undrawn", ResponseEnum.VALIDATION_ERROR);
        LocalDate today = LocalDate.now();
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        List<LoanInstalment> future = schedule.stream().filter(i -> i.getDueDate().isAfter(today) && untouched(i)).toList();
        if (future.isEmpty()) throw new AfriException("No instalment is left to spread the tranche over", ResponseEnum.VALIDATION_ERROR);
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        int version = Optional.ofNullable(loan.getScheduleVersion()).orElse(1);
        snapshot(loan, schedule, version, "Before tranche " + t.getNumber());

        // the remaining principal plus the tranche, over the instalments not yet due, from the last due date before them
        BigDecimal base = future.stream().map(LoanInstalment::getPrincipalDue).reduce(BigDecimal.ZERO, BigDecimal::add).add(t.getAmount());
        LocalDate from = schedule.stream().filter(i -> !i.getDueDate().isAfter(today)).map(LoanInstalment::getDueDate).max(LocalDate::compareTo).orElse(loan.getDisbursedOn());
        int scale = future.get(0).getPrincipalDue().scale();
        ScheduleCalculator.Schedule s = ScheduleCalculator.calculate(new ScheduleCalculator.Input(base, future.size(), loan.getFrequency(), loan.getInterestMethod(), loan.getRate(),
                v.getLoanTerms().getDaysInYear() == null ? 365 : v.getLoanTerms().getDaysInYear(), 0, 0, from, List.of(), Math.max(scale, 0)),
                ProductServiceImpl.options(v.getLoanTerms(), dueDates == null ? null : dueDates.of(loan.getTenantId())));
        for (int k = 0; k < future.size(); k++) {
            LoanInstalment i = future.get(k);
            ScheduleCalculator.Line line = s.lines().get(k);
            i.setPrincipalDue(line.principal());
            i.setInterestDue(line.interest());
        }
        instalmentRepository.saveAll(future);

        // Dr loan portfolio; Cr the payout channel
        LoanBook.ChannelLeg leg = book.channel(loan.getTenantId(), loan.getBranchId(), t.getChannel(), ctx.userId(), false, t.getAmount(), loan.getCurrency());
        LoanTransaction x = book.newTransaction(loan, LoanTransactionType.DISBURSEMENT, t.getAmount(), t.getChannel(), today, ctx.userId());
        x.setPrincipalPart(t.getAmount());
        x.setExternalRef(t.getReference());
        x.setIdempotencyKey("TRANCHE:" + t.getId());
        x.setNarration("Tranche " + t.getNumber() + " of " + loan.getLoanNo() + ": " + t.getConditionMet());
        x = transactionRepository.save(x);
        x.setJournalEntryId(book.post(loan, "LOAN_TRANCHE:" + t.getId(), "LOAN_TRANCHE_DISBURSED", "Tranche " + t.getNumber() + " of", today,
                List.of(book.debit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), t.getAmount()), book.channelLine(loan, leg, t.getAmount(), false)), ctx.userId()));
        transactionRepository.save(x);
        book.recordCash(loan.getTenantId(), leg, false, t.getAmount(), x, ctx.userId());

        loan.setPrincipal(loan.getPrincipal().add(t.getAmount()));
        loan.setScheduleVersion(version + 1);
        loanRepository.save(loan);
        t.setStatus(LoanTranche.Status.DISBURSED);
        t.setDisbursedOn(today);
        t.setTransactionId(x.getId());
        log.info("LOAN_TRANCHE {} of {}: {} paid, spread over {} instalment(s)", t.getNumber(), loan.getLoanNo(), t.getAmount(), future.size());
        return trancheRepository.save(t);
    }

    @Transactional(readOnly = true)
    public TrancheView view(UUID loanId, AuthContext ctx) {
        Loan loan = loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        LoanApplication a = application(loan);
        return new TrancheView(a.getAmount(), loan.getPrincipal(), a.getAmount().subtract(loan.getPrincipal()).max(BigDecimal.ZERO), trancheRepository.findByLoanIdOrderByNumber(loan.getId()));
    }

    private static boolean untouched(LoanInstalment i) {
        return i.getPrincipalPaid().signum() == 0 && i.getInterestPaid().signum() == 0 && i.getFeePaid().signum() == 0 && i.getPenaltyPaid().signum() == 0
                && i.getInterestRecognised().signum() == 0;
    }

    private void snapshot(Loan loan, List<LoanInstalment> schedule, int version, String reason) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LoanInstalment i : schedule) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", i.getNumber());
            m.put("dueDate", i.getDueDate().toString());
            m.put("principalDue", i.getPrincipalDue());
            m.put("interestDue", i.getInterestDue());
            m.put("feeDue", i.getFeeDue());
            m.put("principalPaid", i.getPrincipalPaid());
            m.put("interestPaid", i.getInterestPaid());
            m.put("status", i.getStatus().name());
            rows.add(m);
        }
        if (versionRepository.findByLoanIdOrderByVersionNo(loan.getId()).stream().anyMatch(x -> x.getVersionNo() == version)) return;
        LoanScheduleVersion s = new LoanScheduleVersion();
        s.setLoanId(loan.getId());
        s.setVersionNo(version);
        s.setReason(reason);
        s.setRows(JSON.writeValueAsString(rows));
        versionRepository.save(s);
    }

    private LoanApplication application(Loan loan) {
        return applicationRepository.findById(loan.getApplicationId()).orElseThrow(() -> new AfriException("The loan's application is missing", ResponseEnum.NOT_FOUND));
    }

    private Loan active(UUID loanId, AuthContext ctx) {
        Loan loan = loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return loan;
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
