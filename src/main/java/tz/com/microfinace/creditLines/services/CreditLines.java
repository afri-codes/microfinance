package tz.com.microfinace.creditLines.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.creditLines.entities.*;
import tz.com.microfinace.creditLines.repositories.*;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.eod.services.CreditLineEndOfDay;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.DisbursementFraudCheck;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Revolving credit lines (BP-68): approved limits drawn by app, USSD, agent or branch after AML and fraud checks;
 * interest accrues daily on the drawn balance; a statement each month sets a minimum payment, taken from savings on its
 * due date where the customer asked; repayments go to interest first and restore the limit; a missed minimum freezes new
 * drawdowns until it is paid; the limit is reviewed every few months.
 * <p>
 * Ledger: drawdown Dr 1250 Cr the payout channel; interest Dr 1260 Cr 4150; repayment Dr the channel Cr 1260 then 1250.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditLines implements CreditLineEndOfDay, SubledgerSource {
    static final String PRINCIPAL = "1250", INTEREST_RECEIVABLE = "1260", INTEREST_INCOME = "4150";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100), DAYS = BigDecimal.valueOf(365);
    private static final Set<CreditLine.Status> OPEN = EnumSet.of(CreditLine.Status.ACTIVE, CreditLine.Status.FROZEN, CreditLine.Status.EXPIRED);

    private final CreditLineRepository lineRepository;
    private final LineTransactionRepository transactionRepository;
    private final LineStatementRepository statementRepository;
    private final LineReviewRepository reviewRepository;
    private final CustomerService customerService;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final LoanBook loanBook;
    private final SavingsDirectory savings;
    private final TransactionMonitor monitor;
    private final Notifier notifier;
    private final PlatformTransactionManager transactionManager;
    private final tz.com.microfinace.accounting.services.ReportService reportService;
    @Autowired(required = false)
    @Lazy
    private DisbursementFraudCheck fraudCheck;

    public record ProposeRequest(UUID customerId, BigDecimal creditLimit, BigDecimal annualRate, Integer availableMonths, Integer reviewMonths,
                                 BigDecimal minPaymentPercent, BigDecimal minPaymentFloor, Integer statementDay, Integer paymentDays, UUID autoRepayAccountId,
                                 String reason) {
    }

    public record MoneyRequest(BigDecimal amount, Channel channel, String reference, String requestedVia) {
    }

    public record ReviewDecision(LineReview.Decision decision, BigDecimal newLimit, String reason) {
    }

    public record LineView(CreditLine line, BigDecimal available, BigDecimal totalOwed, LineStatement currentStatement, List<LineTransaction> transactions,
                           List<LineReview> reviews) {
    }

    public record Recommendation(LineReview.Decision decision, BigDecimal suggestedLimit, Map<String, Object> behaviour) {
    }

    // ---------------------------------------------------------------- set up

    @Transactional
    public CreditLine propose(ProposeRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.customerId() == null || r.creditLimit() == null || r.creditLimit().signum() <= 0 || r.annualRate() == null || r.reason() == null || r.reason().isBlank()) {
            throw new AfriException("Give the customer, a positive limit, the annual rate and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.annualRate().signum() < 0 || r.annualRate().compareTo(BigDecimal.valueOf(200)) > 0) throw new AfriException("Annual rate 0 to 200%", ResponseEnum.VALIDATION_ERROR);
        CustomerProductView c = customerService.getForProducts(tenantId, r.customerId());
        int statementDay = Optional.ofNullable(r.statementDay()).orElse(25), paymentDays = Optional.ofNullable(r.paymentDays()).orElse(14);
        if (statementDay < 1 || statementDay > 28 || paymentDays < 1 || paymentDays > 28) throw new AfriException("Statement day 1-28, payment days 1-28", ResponseEnum.VALIDATION_ERROR);
        if (r.autoRepayAccountId() != null && !savings.customerOf(tenantId, r.autoRepayAccountId()).equals(c.id())) {
            throw new AfriException("Auto-repay from one of the customer's own savings accounts", ResponseEnum.VALIDATION_ERROR);
        }
        if (lineRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, c.id()).stream()
                .anyMatch(l -> l.getStatus() == CreditLine.Status.PROPOSED || OPEN.contains(l.getStatus()))) {
            throw new AfriException("The customer already has a credit line", ResponseEnum.VALIDATION_ERROR);
        }
        CreditLine l = new CreditLine();
        l.setTenantId(tenantId);
        l.setLineNo(DocumentNumbers.next("CL", no -> lineRepository.existsByTenantIdAndLineNo(tenantId, no)));
        l.setCustomerId(c.id());
        l.setBranchId(c.branchId());
        l.setOfficerId(ctx.userId());
        l.setCurrency(reportService.baseCurrency(tenantId));
        l.setCreditLimit(r.creditLimit().setScale(2, RoundingMode.HALF_UP));
        l.setAnnualRate(r.annualRate());
        int months = Optional.ofNullable(r.availableMonths()).orElse(12);
        l.setAvailableUntil(LocalDate.now().plusMonths(months));
        l.setReviewMonths(Optional.ofNullable(r.reviewMonths()).orElse(6));
        l.setNextReviewOn(LocalDate.now().plusMonths(l.getReviewMonths()));
        l.setMinPaymentPercent(Optional.ofNullable(r.minPaymentPercent()).orElse(BigDecimal.TEN));
        l.setMinPaymentFloor(Optional.ofNullable(r.minPaymentFloor()).orElse(BigDecimal.ZERO));
        l.setStatementDay(statementDay);
        l.setPaymentDays(paymentDays);
        l.setAutoRepayAccountId(r.autoRepayAccountId());
        l.setProposalReason(r.reason().trim());
        l.setCreatedBy(ctx.userId());
        return lineRepository.save(l);
    }

    @Transactional
    public CreditLine decide(UUID id, boolean approve, String reason, AuthContext ctx) {
        CreditLine l = find(id, ctx);
        if (l.getStatus() != CreditLine.Status.PROPOSED) throw new AfriException("The line is " + l.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(l.getOfficerId(), ctx.userId());
        if (!approve) {
            if (reason == null || reason.isBlank()) throw new AfriException("Say why it is declined", ResponseEnum.VALIDATION_ERROR);
            l.setStatus(CreditLine.Status.REJECTED);
            l.setStatusReason(reason.trim());
            return lineRepository.save(l);
        }
        if (!customerService.getForProducts(l.getTenantId(), l.getCustomerId()).isActive()) {
            throw new AfriException("The customer is not active (KYC)", ResponseEnum.VALIDATION_ERROR);
        }
        for (String code : List.of(PRINCIPAL, INTEREST_RECEIVABLE, INTEREST_INCOME)) glAccounts.ensureDefaultAccount(l.getTenantId(), code, ctx.userId());
        l.setStatus(CreditLine.Status.ACTIVE);
        l.setApprovedBy(ctx.userId());
        l.setApprovedAt(LocalDateTime.now());
        l.setLastAccruedOn(LocalDate.now());
        log.info("Credit line {} of {} {} approved by {}", l.getLineNo(), l.getCreditLimit(), l.getCurrency(), ctx.userId());
        return lineRepository.save(l);
    }

    // ---------------------------------------------------------------- money

    @Transactional
    public LineTransaction drawdown(UUID id, MoneyRequest r, AuthContext ctx) {
        CreditLine l = lineRepository.lock(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Credit line not found", ResponseEnum.NOT_FOUND));
        return drawdown(l, r, ctx.userId());
    }

    /** By the customer in the app or by USSD (after their PIN). */
    @Transactional
    public LineTransaction drawdownByCustomer(UUID tenantId, UUID customerId, MoneyRequest r) {
        CreditLine l = lineRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId).stream().filter(x -> OPEN.contains(x.getStatus())).findFirst()
                .orElseThrow(() -> new AfriException("You have no credit line", ResponseEnum.NOT_FOUND));
        return drawdown(lineRepository.lock(l.getId(), tenantId).orElseThrow(), r, null);
    }

    private LineTransaction drawdown(CreditLine l, MoneyRequest r, UUID actorId) {
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || r.reference() == null || r.reference().isBlank()) {
            throw new AfriException("Give a positive amount and a reference", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<LineTransaction> again = transactionRepository.findByLineIdAndReference(l.getId(), r.reference().trim());
        if (again.isPresent()) return again.get();
        Channel channel = r.channel() == null ? Channel.MOBILE_MONEY : r.channel();
        if (channel != Channel.MOBILE_MONEY && channel != Channel.BANK) throw new AfriException("A drawdown is paid by mobile money or bank", ResponseEnum.VALIDATION_ERROR);
        if (l.getStatus() != CreditLine.Status.ACTIVE) {
            throw new AfriException("No drawdowns: the line is " + l.getStatus() + (l.getStatusReason() == null ? "" : " (" + l.getStatusReason() + ")"), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        if (today.isAfter(l.getAvailableUntil())) throw new AfriException("The line was available until " + l.getAvailableUntil(), ResponseEnum.VALIDATION_ERROR);
        BigDecimal amount = r.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(l.available()) > 0) throw new AfriException("Only " + l.available() + " " + l.getCurrency() + " is available", ResponseEnum.VALIDATION_ERROR);
        if (!customerService.getForProducts(l.getTenantId(), l.getCustomerId()).isActive()) throw new AfriException("The customer is not active", ResponseEnum.VALIDATION_ERROR);
        // each drawdown runs the AML and fraud checks before the money leaves (BP-61, BP-39)
        TransactionMonitor.Decision aml = monitor.check(new TransactionMonitor.Check(l.getTenantId(), l.getCustomerId(), "CREDIT_LINE_DRAWDOWN:" + l.getId() + ":" + r.reference().trim(),
                "CREDIT_LINE_DRAWDOWN", true, channel.name(), amount, l.getCurrency(), l.getLineNo(), null, null, null, actorId));
        if (aml.blocked() || aml.held()) throw new AfriException("The drawdown is held for compliance review", ResponseEnum.VALIDATION_ERROR);
        if (fraudCheck != null) {
            String frozen = fraudCheck.check(l.getTenantId(), l.getId(), l.getLineNo(), l.getCustomerId(), l.getOfficerId(), l.getApprovedBy(), actorId, amount, l.getCurrency());
            if (frozen != null) throw new AfriException(frozen, ResponseEnum.VALIDATION_ERROR);
        }
        accrue(l, today.minusDays(1), actorId); // interest up to yesterday on the old balance
        LoanBook.ChannelLeg leg = loanBook.channel(l.getTenantId(), l.getBranchId(), channel, actorId, false, amount, l.getCurrency());
        l.setDrawnPrincipal(l.getDrawnPrincipal().add(amount));
        LineTransaction t = transaction(l, LineTransaction.Type.DRAWDOWN, amount, amount, BigDecimal.ZERO, channel.name(), r.requestedVia(), r.reference().trim(), today);
        t.setJournalEntryId(post(l, "CREDIT_LINE_DRAWDOWN:" + t.getReference(), "CREDIT_LINE_DRAWDOWN", "Drawdown " + l.getLineNo(), today,
                List.of(line(l, PRINCIPAL, amount, null), line(l, leg.accountCode(), null, amount)), actorId));
        lineRepository.save(l);
        return transactionRepository.save(t);
    }

    @Transactional
    public LineTransaction repay(UUID id, MoneyRequest r, AuthContext ctx) {
        CreditLine l = lineRepository.lock(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Credit line not found", ResponseEnum.NOT_FOUND));
        return repay(l, r, ctx.userId());
    }

    LineTransaction repay(CreditLine l, MoneyRequest r, UUID actorId) {
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || r.reference() == null || r.reference().isBlank()) {
            throw new AfriException("Give a positive amount and a reference", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<LineTransaction> again = transactionRepository.findByLineIdAndReference(l.getId(), r.reference().trim());
        if (again.isPresent()) return again.get();
        if (!OPEN.contains(l.getStatus())) throw new AfriException("The line is " + l.getStatus(), ResponseEnum.VALIDATION_ERROR);
        LocalDate today = LocalDate.now();
        accrue(l, today.minusDays(1), actorId);
        BigDecimal amount = r.amount().setScale(2, RoundingMode.HALF_UP), owed = l.getDrawnPrincipal().add(l.getInterestDue());
        if (amount.compareTo(owed) > 0) throw new AfriException("Only " + owed + " " + l.getCurrency() + " is owed", ResponseEnum.VALIDATION_ERROR);
        Channel channel = r.channel() == null ? Channel.MOBILE_MONEY : r.channel();
        String debitAccount;
        if (channel == Channel.SAVINGS_OFFSET) {
            if (l.getAutoRepayAccountId() == null) throw new AfriException("No savings account is linked to the line", ResponseEnum.VALIDATION_ERROR);
            glAccounts.ensureDefaultAccount(l.getTenantId(), LoanBook.OFFSET_CLEARING, actorId);
            savings.offsetForLoan(l.getTenantId(), l.getAutoRepayAccountId(), amount, l.getLineNo(), "CL:" + r.reference().trim(), actorId); // Dr savings, Cr offset clearing
            debitAccount = LoanBook.OFFSET_CLEARING;
        } else if (channel == Channel.MOBILE_MONEY || channel == Channel.BANK) {
            debitAccount = loanBook.channel(l.getTenantId(), l.getBranchId(), channel, actorId, true, amount, l.getCurrency()).accountCode();
        } else {
            throw new AfriException("A repayment comes by mobile money, bank or from savings", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal interest = amount.min(l.getInterestDue()), principal = amount.subtract(interest);
        l.setInterestDue(l.getInterestDue().subtract(interest));
        l.setDrawnPrincipal(l.getDrawnPrincipal().subtract(principal));
        LineTransaction t = transaction(l, LineTransaction.Type.REPAYMENT, amount, principal, interest, channel.name(), r.requestedVia(), r.reference().trim(), today);
        List<PostingService.Line> lines = new ArrayList<>();
        lines.add(line(l, debitAccount, amount, null));
        if (interest.signum() > 0) lines.add(line(l, INTEREST_RECEIVABLE, null, interest));
        if (principal.signum() > 0) lines.add(line(l, PRINCIPAL, null, principal));
        t.setJournalEntryId(post(l, "CREDIT_LINE_REPAYMENT:" + l.getId() + ":" + t.getReference(), "CREDIT_LINE_REPAYMENT", "Repayment " + l.getLineNo(), today, lines, actorId));
        applyToStatements(l, amount, today);
        lineRepository.save(l);
        return transactionRepository.save(t);
    }

    /** Oldest statement first; a line frozen for a missed minimum opens again once nothing is missed. */
    private void applyToStatements(CreditLine l, BigDecimal amount, LocalDate today) {
        BigDecimal left = amount;
        for (LineStatement s : statementRepository.findByLineIdOrderByStatementDate(l.getId())) {
            if (s.getStatus() == LineStatement.Status.PAID || left.signum() <= 0) continue;
            BigDecimal need = s.getMinimumDue().subtract(s.getPaid()).max(BigDecimal.ZERO), part = need.min(left);
            s.setPaid(s.getPaid().add(part));
            left = left.subtract(part);
            if (s.getPaid().compareTo(s.getMinimumDue()) >= 0) s.setStatus(LineStatement.Status.PAID);
            statementRepository.save(s);
        }
        delinquency(l, today);
    }

    @Transactional
    public CreditLine close(UUID id, String reason, AuthContext ctx) {
        CreditLine l = lineRepository.lock(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Credit line not found", ResponseEnum.NOT_FOUND));
        accrue(l, LocalDate.now().minusDays(1), ctx.userId());
        if (l.getDrawnPrincipal().add(l.getInterestDue()).signum() > 0) throw new AfriException("Repay the balance first", ResponseEnum.VALIDATION_ERROR);
        l.setStatus(CreditLine.Status.CLOSED);
        l.setStatusReason(reason == null ? "closed" : reason.trim());
        l.setClosedOn(LocalDate.now());
        return lineRepository.save(l);
    }

    // ---------------------------------------------------------------- end of day

    @Override
    public List<String> runEndOfDay(UUID tenantId, LocalDate date, UUID actorId) {
        List<String> problems = new ArrayList<>();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (CreditLine l : lineRepository.findByTenantIdAndStatusIn(tenantId, OPEN)) {
            try {
                tx.executeWithoutResult(s -> endOfDay(lineRepository.lock(l.getId(), tenantId).orElseThrow(), date, actorId));
            } catch (RuntimeException e) {
                problems.add("Credit line " + l.getLineNo() + ": " + e.getMessage());
            }
        }
        return problems;
    }

    void endOfDay(CreditLine l, LocalDate date, UUID actorId) {
        accrue(l, date, actorId);
        int lastDay = Math.min(l.getStatementDay(), date.lengthOfMonth());
        BigDecimal owed = l.getDrawnPrincipal().add(l.getInterestDue());
        if (date.getDayOfMonth() == lastDay && owed.signum() > 0 && !statementRepository.existsByLineIdAndStatementDate(l.getId(), date)) {
            LineStatement s = new LineStatement();
            s.setTenantId(l.getTenantId());
            s.setLineId(l.getId());
            s.setStatementDate(date);
            s.setPrincipal(l.getDrawnPrincipal());
            s.setInterest(l.getInterestDue());
            s.setMinimumDue(minimum(l));
            s.setDueOn(date.plusDays(l.getPaymentDays()));
            statementRepository.save(s);
            notifier.notify(l.getTenantId(), l.getCustomerId(), NotificationEvent.CREDIT_LINE_STATEMENT, "CL_STATEMENT:" + l.getId() + ":" + date,
                    Map.of("lineNo", l.getLineNo(), "minimumDue", s.getMinimumDue().toPlainString(), "currency", l.getCurrency(), "dueOn", s.getDueOn().toString(),
                            "balance", owed.toPlainString()));
        }
        // the minimum from savings on its due date, where the customer asked for it
        if (l.getAutoRepayAccountId() != null) {
            BigDecimal due = statementRepository.findByLineIdOrderByStatementDate(l.getId()).stream()
                    .filter(s -> s.getStatus() != LineStatement.Status.PAID && !s.getDueOn().isAfter(date)).map(s -> s.getMinimumDue().subtract(s.getPaid()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).min(l.getDrawnPrincipal().add(l.getInterestDue()));
            BigDecimal inSavings = savings.balance(l.getTenantId(), l.getAutoRepayAccountId()).map(SavingsDirectory.AccountBalance::balance).orElse(BigDecimal.ZERO);
            BigDecimal take = due.min(inSavings);
            if (take.signum() > 0) repay(l, new MoneyRequest(take, Channel.SAVINGS_OFFSET, "AUTO:" + date, "AUTO"), actorId);
        }
        delinquency(l, date);
        if (l.getStatus() == CreditLine.Status.ACTIVE && date.isAfter(l.getAvailableUntil())) {
            l.setStatus(CreditLine.Status.EXPIRED);
            l.setStatusReason("availability period ended " + l.getAvailableUntil());
        }
        lineRepository.save(l);
    }

    /** A minimum past its due date and not paid: days past due count from the oldest; new drawdowns stop (BP-68, BP-27). */
    private void delinquency(CreditLine l, LocalDate date) {
        LocalDate oldest = null;
        for (LineStatement s : statementRepository.findByLineIdOrderByStatementDate(l.getId())) {
            if (s.getStatus() == LineStatement.Status.PAID) continue;
            if (s.getDueOn().isBefore(date)) {
                if (s.getStatus() != LineStatement.Status.MISSED) {
                    s.setStatus(LineStatement.Status.MISSED);
                    statementRepository.save(s);
                }
                if (oldest == null) oldest = s.getDueOn();
            }
        }
        l.setDpd(oldest == null ? 0 : (int) ChronoUnit.DAYS.between(oldest, date));
        if (oldest != null && l.getStatus() == CreditLine.Status.ACTIVE) {
            l.setStatus(CreditLine.Status.FROZEN);
            l.setStatusReason("minimum payment due " + oldest + " not paid");
            log.info("Credit line {} frozen: {}", l.getLineNo(), l.getStatusReason());
        } else if (oldest == null && l.getStatus() == CreditLine.Status.FROZEN && l.getStatusReason() != null && l.getStatusReason().startsWith("minimum payment")) {
            l.setStatus(CreditLine.Status.ACTIVE);
            l.setStatusReason(null);
        }
    }

    /** Daily interest on the drawn balance up to the date (actual/365), one journal per run. */
    void accrue(CreditLine l, LocalDate upTo, UUID actorId) {
        LocalDate from = l.getLastAccruedOn() == null ? upTo : l.getLastAccruedOn();
        if (!upTo.isAfter(from)) return;
        long days = ChronoUnit.DAYS.between(from, upTo);
        BigDecimal exact = l.getDrawnPrincipal().multiply(l.getAnnualRate(), MathContext.DECIMAL64).divide(HUNDRED, MathContext.DECIMAL64)
                .divide(DAYS, MathContext.DECIMAL64).multiply(BigDecimal.valueOf(days)).add(l.getInterestCarry());
        BigDecimal posted = exact.setScale(2, RoundingMode.DOWN);
        l.setInterestCarry(exact.subtract(posted));
        l.setLastAccruedOn(upTo);
        if (posted.signum() <= 0) return;
        l.setInterestDue(l.getInterestDue().add(posted));
        LineTransaction t = transaction(l, LineTransaction.Type.INTEREST, posted, BigDecimal.ZERO, posted, null, "SYSTEM", "INTEREST:" + upTo, upTo);
        t.setJournalEntryId(post(l, "CREDIT_LINE_INTEREST:" + l.getId() + ":" + upTo, "CREDIT_LINE_INTEREST", "Interest " + from.plusDays(1) + " to " + upTo + " " + l.getLineNo(),
                upTo, List.of(line(l, INTEREST_RECEIVABLE, posted, null), line(l, INTEREST_INCOME, null, posted)), actorId));
        transactionRepository.save(t);
    }

    static BigDecimal minimumOf(BigDecimal principal, BigDecimal interest, BigDecimal pct, BigDecimal floor) {
        BigDecimal owed = principal.add(interest);
        BigDecimal m = principal.multiply(pct).divide(HUNDRED, 2, RoundingMode.HALF_UP).add(interest).max(floor);
        return m.min(owed);
    }

    private BigDecimal minimum(CreditLine l) {
        return minimumOf(l.getDrawnPrincipal(), l.getInterestDue(), l.getMinPaymentPercent(), l.getMinPaymentFloor());
    }

    // ---------------------------------------------------------------- reviews

    /** From the behaviour since the last review: missed minimums, the worst days past due, how much of the limit is used. */
    @Transactional(readOnly = true)
    public Recommendation recommend(UUID id, AuthContext ctx) {
        return recommend(find(id, ctx));
    }

    Recommendation recommend(CreditLine l) {
        LocalDate since = l.getNextReviewOn().minusMonths(l.getReviewMonths());
        List<LineStatement> st = statementRepository.findByLineIdOrderByStatementDate(l.getId()).stream().filter(s -> !s.getStatementDate().isBefore(since)).toList();
        long missed = st.stream().filter(s -> s.getStatus() == LineStatement.Status.MISSED || s.getStatus() == LineStatement.Status.OPEN && s.getDueOn().isBefore(LocalDate.now())).count();
        BigDecimal use = l.getCreditLimit().signum() == 0 ? BigDecimal.ZERO : l.getDrawnPrincipal().multiply(HUNDRED).divide(l.getCreditLimit(), 2, RoundingMode.HALF_UP);
        LineReview.Decision d;
        BigDecimal limit = l.getCreditLimit();
        if (l.getDpd() > 90) d = LineReview.Decision.CLOSE;
        else if (missed >= 2 || l.getDpd() > 30) d = LineReview.Decision.FREEZE;
        else if (missed == 1) {
            d = LineReview.Decision.DECREASE;
            limit = l.getCreditLimit().multiply(BigDecimal.valueOf(0.75)).max(l.getDrawnPrincipal()).setScale(0, RoundingMode.DOWN);
        } else if (st.size() >= 3 && use.compareTo(BigDecimal.valueOf(50)) >= 0) {
            d = LineReview.Decision.INCREASE;
            limit = l.getCreditLimit().multiply(BigDecimal.valueOf(1.25)).setScale(0, RoundingMode.DOWN);
        } else d = LineReview.Decision.KEEP;
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("since", since.toString());
        b.put("statements", st.size());
        b.put("missedMinimums", missed);
        b.put("daysPastDue", l.getDpd());
        b.put("utilisationPercent", use);
        return new Recommendation(d, limit, b);
    }

    @Transactional(readOnly = true)
    public List<CreditLine> reviewsDue(AuthContext ctx) {
        LocalDate today = LocalDate.now();
        return lineRepository.findByTenantIdAndStatusIn(requireTenant(ctx), OPEN).stream().filter(l -> !l.getNextReviewOn().isAfter(today)).toList();
    }

    /** By a credit manager (not the line's officer); the system's recommendation is kept beside the decision. */
    @Transactional
    public CreditLine review(UUID id, ReviewDecision r, AuthContext ctx) {
        CreditLine l = lineRepository.lock(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Credit line not found", ResponseEnum.NOT_FOUND));
        if (!OPEN.contains(l.getStatus())) throw new AfriException("The line is " + l.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(l.getOfficerId(), ctx.userId());
        if (r == null || r.decision() == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the decision and the reason", ResponseEnum.VALIDATION_ERROR);
        Recommendation rec = recommend(l);
        BigDecimal newLimit = l.getCreditLimit();
        switch (r.decision()) {
            case INCREASE, DECREASE -> {
                if (r.newLimit() == null || r.newLimit().signum() <= 0) throw new AfriException("Give the new limit", ResponseEnum.VALIDATION_ERROR);
                if (r.newLimit().compareTo(l.getDrawnPrincipal()) < 0) throw new AfriException("The limit cannot go below the drawn " + l.getDrawnPrincipal(), ResponseEnum.VALIDATION_ERROR);
                if (r.decision() == LineReview.Decision.INCREASE && l.getDpd() > 0) throw new AfriException("No increase while a minimum is overdue", ResponseEnum.VALIDATION_ERROR);
                newLimit = r.newLimit().setScale(2, RoundingMode.HALF_UP);
            }
            case FREEZE -> {
                l.setStatus(CreditLine.Status.FROZEN);
                l.setStatusReason("review: " + r.reason().trim());
            }
            case CLOSE -> {
                l.setStatus(CreditLine.Status.FROZEN); // no more drawdowns; it closes when repaid
                l.setStatusReason("review: to close when repaid. " + r.reason().trim());
                l.setAvailableUntil(LocalDate.now().minusDays(1));
            }
            case KEEP -> {
                if (l.getStatus() == CreditLine.Status.FROZEN && l.getStatusReason() != null && l.getStatusReason().startsWith("review:") && l.getDpd() == 0) {
                    l.setStatus(CreditLine.Status.ACTIVE);
                    l.setStatusReason(null);
                }
            }
        }
        LineReview v = new LineReview();
        v.setTenantId(l.getTenantId());
        v.setLineId(l.getId());
        v.setRecommended(rec.decision());
        v.setDecision(r.decision());
        v.setOldLimit(l.getCreditLimit());
        v.setNewLimit(newLimit);
        v.setBehaviour(JSON.writeValueAsString(rec.behaviour()));
        v.setReason(r.reason().trim());
        v.setCreatedBy(ctx.userId());
        reviewRepository.save(v);
        l.setCreditLimit(newLimit);
        l.setNextReviewOn(LocalDate.now().plusMonths(l.getReviewMonths()));
        return lineRepository.save(l);
    }

    // ---------------------------------------------------------------- views

    @Transactional(readOnly = true)
    public LineView view(UUID id, AuthContext ctx) {
        return view(find(id, ctx));
    }

    @Transactional(readOnly = true)
    public Optional<LineView> viewOfCustomer(UUID tenantId, UUID customerId) {
        return lineRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId).stream().filter(l -> OPEN.contains(l.getStatus())).findFirst().map(this::view);
    }

    private LineView view(CreditLine l) {
        List<LineStatement> st = statementRepository.findByLineIdOrderByStatementDate(l.getId());
        return new LineView(l, l.getStatus() == CreditLine.Status.ACTIVE ? l.available() : BigDecimal.ZERO, l.getDrawnPrincipal().add(l.getInterestDue()),
                st.isEmpty() ? null : st.get(st.size() - 1), transactionRepository.findByLineIdOrderByCreatedAt(l.getId()), reviewRepository.findByLineIdOrderByCreatedAt(l.getId()));
    }

    @Transactional(readOnly = true)
    public List<CreditLine> lines(AuthContext ctx) {
        return lineRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- reconciliation

    @Override
    public String name() {
        return "Credit lines";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (CreditLine l : lineRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(CreditLine.Status.ACTIVE, CreditLine.Status.FROZEN, CreditLine.Status.EXPIRED,
                CreditLine.Status.CLOSED))) {
            out.merge(PRINCIPAL + "|" + l.getCurrency(), l.getDrawnPrincipal(), BigDecimal::add);
            out.merge(INTEREST_RECEIVABLE + "|" + l.getCurrency(), l.getInterestDue(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private LineTransaction transaction(CreditLine l, LineTransaction.Type type, BigDecimal amount, BigDecimal principal, BigDecimal interest, String channel, String via,
                                        String reference, LocalDate date) {
        LineTransaction t = new LineTransaction();
        t.setTenantId(l.getTenantId());
        t.setLineId(l.getId());
        t.setType(type);
        t.setAmount(amount);
        t.setPrincipalPart(principal);
        t.setInterestPart(interest);
        t.setChannel(channel);
        t.setRequestedVia(via == null ? null : via.trim().toUpperCase(Locale.ROOT));
        t.setReference(reference);
        t.setBusinessDate(date);
        t.setBalanceAfter(l.getDrawnPrincipal().add(l.getInterestDue()));
        return t;
    }

    private PostingService.Line line(CreditLine l, String code, BigDecimal debit, BigDecimal credit) {
        return new PostingService.Line(code, l.getBranchId(), debit, credit, null, l.getCustomerId(), l.getLineNo());
    }

    private UUID post(CreditLine l, String sourceEventId, String eventType, String description, LocalDate date, List<PostingService.Line> lines, UUID actorId) {
        return postingService.post(new PostingService.Posting(l.getTenantId(), sourceEventId, eventType, date, description, l.getCurrency(), lines, actorId)).getId();
    }

    private CreditLine find(UUID id, AuthContext ctx) {
        return lineRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Credit line not found", ResponseEnum.NOT_FOUND));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
