package tz.com.microfinace.eod.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.CashDirectory;
import tz.com.microfinace.eod.dto.*;
import tz.com.microfinace.eod.entities.*;
import tz.com.microfinace.eod.repositories.*;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
public class EodServiceImpl implements EodService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private CreditLineEndOfDay creditLines;

    /** Subledgers of other modules (group funds, ...), when present. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private List<SubledgerSource> otherSubledgers = List.of();

    static final EodSettings DEFAULTS = new EodSettings(null, BigDecimal.ONE, BigDecimal.valueOf(5), BigDecimal.valueOf(25), BigDecimal.valueOf(50),
            BigDecimal.valueOf(100), "5200", "1290");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final BusinessDayRepository businessDayRepository;
    private final EodRunRepository runRepository;
    private final EodSettingsRepository settingsRepository;
    private final ParSnapshotRepository snapshotRepository;
    private final LoanPortfolio loanPortfolio;
    private final SavingsDirectory savingsDirectory;
    private final CashDirectory cashDirectory;
    private final LedgerBalances ledgerBalances;
    private final PostingService postingService;
    private final GlAccountDirectory glAccountDirectory;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate tx;
    private final tz.com.microfinace.accounting.services.FxRevaluation fxRevaluation;
    private final EclRunner eclRunner;
    private final CollectionsRunner collectionsRunner;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.accounting.services.FixedAssets fixedAssets;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.reporting.services.DailySnapshot dailySnapshot;

    public EodServiceImpl(BusinessDayRepository businessDayRepository, EodRunRepository runRepository, EodSettingsRepository settingsRepository,
                          ParSnapshotRepository snapshotRepository, LoanPortfolio loanPortfolio, SavingsDirectory savingsDirectory,
                          CashDirectory cashDirectory, LedgerBalances ledgerBalances, PostingService postingService, GlAccountDirectory glAccountDirectory,
                          ApplicationEventPublisher eventPublisher, PlatformTransactionManager transactionManager,
                          tz.com.microfinace.accounting.services.FxRevaluation fxRevaluation, EclRunner eclRunner,
                          CollectionsRunner collectionsRunner) {
        this.collectionsRunner = collectionsRunner;
        this.fxRevaluation = fxRevaluation;
        this.eclRunner = eclRunner;
        this.businessDayRepository = businessDayRepository;
        this.runRepository = runRepository;
        this.settingsRepository = settingsRepository;
        this.snapshotRepository = snapshotRepository;
        this.loanPortfolio = loanPortfolio;
        this.savingsDirectory = savingsDirectory;
        this.cashDirectory = cashDirectory;
        this.ledgerBalances = ledgerBalances;
        this.postingService = postingService;
        this.glAccountDirectory = glAccountDirectory;
        this.eventPublisher = eventPublisher;
        this.tx = new TransactionTemplate(transactionManager);
    }

    // ---------------------------------------------------------------- API

    @Override
    public EodStatus status(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate last = businessDayRepository.findByTenantId(tenantId).map(BusinessDay::getLastClosedDate).orElse(null);
        LocalDate next = nextDate(last);
        EodRunResponse lastRun = runRepository.findTop30ByTenantIdOrderByBusinessDateDesc(tenantId).stream().findFirst().map(EodRunResponse::from).orElse(null);
        return new EodStatus(last, next, openItems(tenantId, next), lastRun);
    }

    @Override
    public EodRunResponse run(LocalDate date, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate last = businessDayRepository.findByTenantId(tenantId).map(BusinessDay::getLastClosedDate).orElse(null);
        return EodRunResponse.from(runDay(tenantId, date != null ? date : nextDate(last), ctx.userId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<EodRunResponse> history(AuthContext ctx) {
        return runRepository.findTop30ByTenantIdOrderByBusinessDateDesc(requireTenant(ctx)).stream().map(EodRunResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public EodRunResponse getRun(UUID runId, AuthContext ctx) {
        return runRepository.findByIdAndTenantId(runId, requireTenant(ctx)).map(EodRunResponse::from)
                .orElseThrow(() -> new AfriException("End-of-day run not found", ResponseEnum.NOT_FOUND));
    }

    @Override
    @Transactional(readOnly = true)
    public EodSettingsDto getSettings(AuthContext ctx) {
        return dto(settings(requireTenant(ctx)));
    }

    @Override
    @Transactional
    public EodSettingsDto updateSettings(EodSettingsDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<String> problems = new ArrayList<>();
        glAccountDirectory.postingProblem(tenantId, r.getProvisionExpenseAccount(), AccountType.EXPENSE).ifPresent(problems::add);
        glAccountDirectory.postingProblem(tenantId, r.getAllowanceAccount(), AccountType.ASSET).ifPresent(problems::add);
        if (!problems.isEmpty()) throw new AfriException(String.join("; ", problems), ResponseEnum.VALIDATION_ERROR);
        EodSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            EodSettings fresh = new EodSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setCurrentRate(r.getCurrentRate());
        s.setEspeciallyMentionedRate(r.getEspeciallyMentionedRate());
        s.setSubstandardRate(r.getSubstandardRate());
        s.setDoubtfulRate(r.getDoubtfulRate());
        s.setLossRate(r.getLossRate());
        s.setProvisionExpenseAccount(r.getProvisionExpenseAccount().trim());
        s.setAllowanceAccount(r.getAllowanceAccount().trim());
        s.setUpdatedBy(ctx.userId());
        return dto(settingsRepository.save(s));
    }

    @Override
    @Transactional(readOnly = true)
    public ParReport par(LocalDate date, UUID branchId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate day = date != null ? date
                : businessDayRepository.findByTenantId(tenantId).map(BusinessDay::getLastClosedDate).orElse(null); // a closed day with no loans is an empty report
        if (day == null) {
            throw new AfriException("No end-of-day has classified the portfolio yet", ResponseEnum.NOT_FOUND);
        }
        List<ParSnapshot> rows = snapshotRepository.findByTenantIdAndSnapshotDate(tenantId, day).stream()
                .filter(s -> branchId == null || s.getBranchId().equals(branchId)).toList();
        BigDecimal gross = sum(rows, s -> true);
        List<ParReport.ClassRow> classes = new ArrayList<>();
        EodSettings settings = settings(tenantId);
        for (ParClass c : ParClass.values()) {
            List<ParSnapshot> in = rows.stream().filter(s -> s.getParClass() == c).toList();
            classes.add(new ParReport.ClassRow(c, in.size(), sum(in, s -> true), settings.rate(c),
                    in.stream().map(ParSnapshot::getProvisionRequired).reduce(BigDecimal.ZERO, BigDecimal::add)));
        }
        return new ParReport(day, branchId, rows.size(), gross, ratio(sum(rows, s -> s.getDpd() > 0), gross), ratio(sum(rows, s -> s.getDpd() > 30), gross),
                ratio(sum(rows, s -> s.getDpd() > 90), gross), rows.stream().map(ParSnapshot::getProvisionRequired).reduce(BigDecimal.ZERO, BigDecimal::add), classes);
    }

    // ---------------------------------------------------------------- the run

    /** Runs (or resumes) the end-of-day of one date; days are closed one after the other. */
    @Override
    public EodRun runDay(UUID tenantId, LocalDate date, UUID actorId) {
        BusinessDay day = businessDayRepository.findByTenantId(tenantId).orElseGet(() -> {
            BusinessDay fresh = new BusinessDay();
            fresh.setTenantId(tenantId);
            return businessDayRepository.save(fresh);
        });
        if (day.getLastClosedDate() != null && !date.equals(day.getLastClosedDate().plusDays(1))) {
            throw new AfriException("The next day to close is " + day.getLastClosedDate().plusDays(1), ResponseEnum.VALIDATION_ERROR);
        }
        if (!date.isBefore(LocalDate.now())) {
            throw new AfriException(date + " has not ended yet", ResponseEnum.VALIDATION_ERROR);
        }
        EodRun run = runRepository.findByTenantIdAndBusinessDate(tenantId, date).orElseGet(() -> {
            EodRun fresh = new EodRun();
            fresh.setTenantId(tenantId);
            fresh.setBusinessDate(date);
            fresh.setCreatedBy(actorId);
            for (EodStepName n : EodStepName.values()) fresh.getSteps().add(new EodStep(n, EodStepStatus.PENDING, null, null));
            return fresh;
        });
        if (run.getStatus() == EodRunStatus.COMPLETED) return run;
        // a run retried after an upgrade gets the steps added since, in their place
        Map<EodStepName, EodStep> have = new EnumMap<>(EodStepName.class);
        run.getSteps().forEach(st -> have.put(st.getName(), st));
        if (have.size() < EodStepName.values().length) {
            List<EodStep> steps = new ArrayList<>();
            for (EodStepName n : EodStepName.values()) steps.add(have.getOrDefault(n, new EodStep(n, EodStepStatus.PENDING, null, null)));
            run.getSteps().clear();
            run.getSteps().addAll(steps);
        }
        run.setStatus(EodRunStatus.RUNNING);
        run.setAttempts(run.getAttempts() + 1);
        run = runRepository.save(run);
        for (int i = 0; i < run.getSteps().size(); i++) {
            EodStep step = run.getSteps().get(i); // from the latest saved copy: save() returns a new instance outside a transaction
            if (step.getStatus() == EodStepStatus.DONE || step.getStatus() == EodStepStatus.SKIPPED) continue;
            String problem;
            try {
                problem = execute(step, tenantId, date, actorId);
            } catch (RuntimeException e) {
                log.error("End-of-day {} step {} failed for tenant {}", date, step.getName(), tenantId, e);
                problem = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            step.setFinishedAt(LocalDateTime.now());
            if (problem != null) {
                step.setStatus(EodStepStatus.FAILED);
                step.setMessage(truncate(problem));
                run.setStatus(step.getName() == EodStepName.PRECHECKS ? EodRunStatus.BLOCKED : EodRunStatus.FAILED);
                log.warn("End-of-day {} for tenant {} stopped at {}: {}", date, tenantId, step.getName(), problem);
                return runRepository.save(run);
            }
            if (step.getStatus() != EodStepStatus.SKIPPED) step.setStatus(EodStepStatus.DONE);
            run = runRepository.save(run);
        }
        run.setStatus(EodRunStatus.COMPLETED);
        run.setFinishedAt(LocalDateTime.now());
        day.setLastClosedDate(date);
        businessDayRepository.save(day);
        eventPublisher.publishEvent(new BusinessDateChanged(tenantId, date, actorId));
        log.info("End-of-day {} completed for tenant {}", date, tenantId);
        return runRepository.save(run);
    }

    /** Runs one step; returns what stops the day, or null. */
    private String execute(EodStep step, UUID tenantId, LocalDate date, UUID actorId) {
        step.setMessage(null);
        return switch (step.getName()) {
            case PRECHECKS -> {
                List<String> open = openItems(tenantId, date);
                yield open.isEmpty() ? null : String.join("; ", open);
            }
            case LOANS -> joinErrors(loanPortfolio.runEndOfDay(tenantId, date, actorId));
            case SAVINGS -> joinErrors(savingsDirectory.runEndOfDay(tenantId, date, actorId));
            case CREDIT_LINES -> creditLines == null ? null : joinErrors(creditLines.runEndOfDay(tenantId, date, actorId));
            case PAR_CLASSIFICATION -> {
                int loans = tx.execute(status -> classify(tenantId, date));
                step.setMessage(loans + " loan(s) classified");
                yield null;
            }
            case DELINQUENCY -> {
                step.setMessage(collectionsRunner.daily(tenantId, date, actorId));
                yield null;
            }
            case FX_REVALUATION -> {
                String done = fxRevaluation.revalue(tenantId, date, actorId);
                if (done == null) step.setStatus(EodStepStatus.SKIPPED);
                else step.setMessage(done);
                yield null;
            }
            case RECONCILIATION -> {
                List<String> breaks = reconcile(tenantId);
                if (breaks.isEmpty()) step.setMessage("Loans, savings and cash agree with the ledger");
                yield breaks.isEmpty() ? null : String.join("; ", breaks);
            }
            case PROVISIONING -> {
                if (!date.equals(YearMonth.from(date).atEndOfMonth())) {
                    step.setStatus(EodStepStatus.SKIPPED);
                    yield null;
                }
                step.setMessage(provision(tenantId, date, actorId));
                yield null;
            }
            case ECL -> {
                String done = date.equals(YearMonth.from(date).atEndOfMonth()) ? eclRunner.monthEnd(tenantId, date, actorId) : null;
                if (done == null) step.setStatus(EodStepStatus.SKIPPED);
                else step.setMessage(done);
                yield null;
            }
            case DEPRECIATION -> {
                String done = fixedAssets != null && date.equals(YearMonth.from(date).atEndOfMonth()) ? fixedAssets.monthEnd(tenantId, date, actorId) : null;
                if (done == null) step.setStatus(EodStepStatus.SKIPPED);
                else step.setMessage(done);
                yield null;
            }
            case REPORT_SNAPSHOT -> {
                if (dailySnapshot == null) step.setStatus(EodStepStatus.SKIPPED);
                else step.setMessage(dailySnapshot.take(tenantId, date));
                yield null;
            }
            case CLOSE_DAY -> null;
        };
    }

    /** What holds back closing a date: open tills, unconfirmed cash movements and maker-checker items (BP-34 step 1). */
    List<String> openItems(UUID tenantId, LocalDate date) {
        List<String> items = new ArrayList<>(cashDirectory.openItems(tenantId, date));
        items.addAll(savingsDirectory.openItems(tenantId));
        items.addAll(loanPortfolio.openItems(tenantId));
        return items;
    }

    /** Every active loan's class and required provision for the date, replacing an earlier snapshot of that date. */
    private int classify(UUID tenantId, LocalDate date) {
        EodSettings settings = settings(tenantId);
        snapshotRepository.deleteSnapshot(tenantId, date);
        List<LoanPortfolio.LoanPosition> loans = loanPortfolio.activeLoans(tenantId);
        for (LoanPortfolio.LoanPosition l : loans) {
            ParClass c = ParClass.of(l.classificationDpd()); // restructured loans keep their class until cured
            ParSnapshot s = new ParSnapshot();
            s.setTenantId(tenantId);
            s.setSnapshotDate(date);
            s.setLoanId(l.loanId());
            s.setLoanNo(l.loanNo());
            s.setBranchId(l.branchId());
            s.setProductId(l.productId());
            s.setDpd(l.dpd());
            s.setParClass(c);
            s.setOutstandingPrincipal(l.principalOutstanding());
            s.setProvisionRate(settings.rate(c));
            s.setProvisionRequired(l.principalOutstanding().multiply(settings.rate(c)).divide(HUNDRED, 2, RoundingMode.HALF_UP));
            snapshotRepository.save(s);
        }
        return loans.size();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> reconciliationBreaks(UUID tenantId) {
        return reconcile(tenantId);
    }

    /** Subledger totals against the ledger accounts they post to (BP-34 step 10); any difference is a break. */
    List<String> reconcile(UUID tenantId) {
        List<String> breaks = new ArrayList<>();
        List<LoanPortfolio.LoanPosition> loans = loanPortfolio.activeLoans(tenantId);
        compare(tenantId, "loan portfolio", sumBy(loans, l -> inCurrency(l.portfolioAccount(), l.currency()), LoanPortfolio.LoanPosition::principalOutstanding),
                true, breaks);
        // a Murabaha's receivable also carries the profit sold but not yet earned (BP-67), held against deferred profit
        compare(tenantId, "interest receivable", sumBy(loans, l -> inCurrency(l.receivableAccount(), l.currency()),
                l -> l.interestReceivable().add(l.deferredProfit() == null ? BigDecimal.ZERO : l.deferredProfit())), true, breaks);
        compare(tenantId, "deferred Murabaha profit", sumBy(loans.stream().filter(l -> l.deferredProfitAccount() != null).toList(),
                l -> inCurrency(l.deferredProfitAccount(), l.currency()), LoanPortfolio.LoanPosition::deferredProfit), false, breaks);
        // deferred fees (BP-55): what the loans still have to release against the deferred fee income account
        compare(tenantId, "deferred loan fees", sumBy(loans,
                l -> inCurrency(l.deferredFeeAccount(), l.currency()), LoanPortfolio.LoanPosition::deferredFees), false, breaks);
        // interest of non-performing loans held in suspense (BP-27)
        compare(tenantId, "interest in suspense", sumBy(loans, l -> inCurrency(l.suspenseAccount(), l.currency()), LoanPortfolio.LoanPosition::interestSuspended),
                false, breaks);
        compare(tenantId, "customer savings", savingsDirectory.balancesByLedgerAccount(tenantId), false, breaks);
        compare(tenantId, "savings interest payable", savingsDirectory.interestPayableByLedgerAccount(tenantId), false, breaks);
        if (cashDirectory.tillsInUse(tenantId)) {
            // per currency: a USD vault against the USD amounts of the vault account (E-30)
            compare(tenantId, "vault cash", cashDirectory.vaultCashByAccount(tenantId), true, breaks);
            compare(tenantId, "till cash", cashDirectory.tillCashByAccount(tenantId), true, breaks);
        }
        for (SubledgerSource source : otherSubledgers) compare(tenantId, source.name(), source.balancesByLedgerAccount(tenantId), source.debitNormal(), breaks);
        if (!ledgerBalances.balanced(tenantId)) breaks.add("the trial balance does not balance");
        return breaks;
    }

    private void compare(UUID tenantId, String what, Map<String, BigDecimal> subledger, boolean debitNormal, List<String> breaks) {
        for (Map.Entry<String, BigDecimal> e : subledger.entrySet()) {
            if (e.getKey() == null) continue;
            // "code|CCY": compared in that currency (BP-53: a USD product against the USD amounts of its ledger account)
            String[] key = e.getKey().split("\\|");
            BigDecimal ledger = key.length == 2 ? ledgerBalances.balanceIn(tenantId, key[0], null, key[1]) : ledgerBalances.balance(tenantId, key[0], null);
            if (!debitNormal) ledger = ledger.negate();
            if (ledger.compareTo(e.getValue()) != 0) {
                breaks.add(what + " " + (key.length == 2 ? key[0] + " (" + key[1] + ")" : key[0]) + ": subledger " + plain(e.getValue()) + ", ledger " + plain(ledger)
                        + " (difference " + plain(ledger.subtract(e.getValue())) + ")");
            }
        }
    }

    /**
     * Month-end loan-loss provision (BP-37 steps 2 and 3): per branch, the allowance is brought to the provision the
     * snapshot requires (Dr Provision expense; Cr Loan-loss allowance, or the reverse). The journal waits for a finance
     * manager's approval.
     */
    private String provision(UUID tenantId, LocalDate date, UUID actorId) {
        EodSettings settings = settings(tenantId);
        Map<UUID, BigDecimal> required = snapshotRepository.findByTenantIdAndSnapshotDate(tenantId, date).stream()
                .collect(Collectors.groupingBy(ParSnapshot::getBranchId, Collectors.reducing(BigDecimal.ZERO, ParSnapshot::getProvisionRequired, BigDecimal::add)));
        // with IFRS 9 on, this is the regulator's provision and stays in the regulatory book (BP-54); the IFRS book has the ECL
        Book book = eclRunner.enabled(tenantId) ? Book.REGULATORY : Book.ALL;
        Map<UUID, BigDecimal> held = new HashMap<>();
        ledgerBalances.balanceByBranch(tenantId, settings.getAllowanceAccount(), Book.REGULATORY)
                .forEach((b, net) -> held.put(b, net.negate())); // allowance is a credit
        Set<UUID> branches = new HashSet<>(required.keySet());
        branches.addAll(held.keySet());
        List<PostingService.Line> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (UUID branch : branches) {
            BigDecimal change = required.getOrDefault(branch, BigDecimal.ZERO).subtract(held.getOrDefault(branch, BigDecimal.ZERO));
            if (change.signum() > 0) {
                lines.add(PostingService.Line.debit(settings.getProvisionExpenseAccount(), branch, change));
                lines.add(PostingService.Line.credit(settings.getAllowanceAccount(), branch, change));
            } else if (change.signum() < 0) {
                lines.add(PostingService.Line.debit(settings.getAllowanceAccount(), branch, change.negate()));
                lines.add(PostingService.Line.credit(settings.getProvisionExpenseAccount(), branch, change.negate()));
            }
            total = total.add(change);
        }
        if (lines.isEmpty()) return "The allowance already matches the required provision";
        var journal = postingService.submitForApproval(new PostingService.Posting(tenantId, "PROVISION:" + YearMonth.from(date), "LOAN_LOSS_PROVISION",
                date, "Loan-loss provision " + YearMonth.from(date) + (book == Book.REGULATORY ? " (regulatory book)" : ""), null, lines, actorId, book));
        return "Provision journal " + journal.getEntryNo() + " (change " + plain(total) + ") waits for approval";
    }

    // ---------------------------------------------------------------- helpers

    EodSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElse(DEFAULTS);
    }

    private static LocalDate nextDate(LocalDate lastClosed) {
        return lastClosed != null ? lastClosed.plusDays(1) : LocalDate.now().minusDays(1);
    }

    private static String inCurrency(String account, String currency) {
        return account == null ? null : currency == null ? account : account + "|" + currency;
    }

    private static <T> Map<String, BigDecimal> sumBy(List<T> rows, java.util.function.Function<T, String> key, java.util.function.Function<T, BigDecimal> value) {
        Map<String, BigDecimal> out = new TreeMap<>();
        rows.forEach(r -> { if (key.apply(r) != null) out.merge(key.apply(r), value.apply(r), BigDecimal::add); });
        return out;
    }

    private static BigDecimal sum(List<ParSnapshot> rows, java.util.function.Predicate<ParSnapshot> filter) {
        return rows.stream().filter(filter).map(ParSnapshot::getOutstandingPrincipal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal ratio(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? BigDecimal.ZERO : part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    private static String joinErrors(List<String> errors) {
        return errors == null || errors.isEmpty() ? null : String.join("; ", errors);
    }

    private static String plain(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String truncate(String s) {
        return s.length() > 3900 ? s.substring(0, 3900) + "..." : s;
    }

    private static EodSettingsDto dto(EodSettings s) {
        return new EodSettingsDto(s.getCurrentRate(), s.getEspeciallyMentionedRate(), s.getSubstandardRate(), s.getDoubtfulRate(), s.getLossRate(),
                s.getProvisionExpenseAccount(), s.getAllowanceAccount());
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("End-of-day runs for an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }
}
