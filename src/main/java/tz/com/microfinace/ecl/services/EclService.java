package tz.com.microfinace.ecl.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.ecl.dto.EclDtos.*;
import tz.com.microfinace.ecl.entities.*;
import tz.com.microfinace.ecl.repositories.*;
import tz.com.microfinace.eod.services.EclRunner;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * IFRS 9 expected credit loss (BP-54, FR-FIN-10). A run stages every active loan and measures its ECL; the risk
 * analyst reviews stage movements and adds overlays (reason and expiry required); a finance manager other than whoever
 * prepared it approves, which posts the allowance movement per branch to the IFRS book only. The regulatory provision
 * (BP-37) stays in the regulatory book.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EclService implements EclRunner {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Until the institution sets its own (BR-33): typical unsecured micro-lending figures, to be replaced by its models. */
    static final List<Parameter> DEFAULT_PARAMETERS = List.of(
            new Parameter(null, 1, BigDecimal.valueOf(3), BigDecimal.valueOf(60)),
            new Parameter(null, 2, BigDecimal.valueOf(25), BigDecimal.valueOf(60)),
            new Parameter(null, 3, BigDecimal.valueOf(100), BigDecimal.valueOf(75)));
    static final List<Scenario> DEFAULT_SCENARIOS = List.of(
            new Scenario("BASE", BigDecimal.valueOf(60), BigDecimal.ONE, BigDecimal.ONE),
            new Scenario("DOWNSIDE", BigDecimal.valueOf(20), new BigDecimal("1.4"), new BigDecimal("1.1")),
            new Scenario("UPSIDE", BigDecimal.valueOf(20), new BigDecimal("0.8"), new BigDecimal("0.95")));
    private static final int SAVE_BATCH = 500;

    private final EclSettingsRepository settingsRepository;
    private final EclParameterRepository parameterRepository;
    private final EclScenarioRepository scenarioRepository;
    private final EclRunRepository runRepository;
    private final EclResultRepository resultRepository;
    private final EclOverlayRepository overlayRepository;
    private final LoanFlagRepository flagRepository;
    private final LoanPortfolio loanPortfolio;
    private final LedgerBalances ledgerBalances;
    private final PostingService postingService;
    private final GlAccountDirectory glAccountDirectory;
    private final FxRates fxRates;
    private final TenantService tenantService;

    // ---------------------------------------------------------------- settings (BR-33)

    @Transactional(readOnly = true)
    public Settings settings(AuthContext ctx) {
        return settings(requireTenant(ctx));
    }

    Settings settings(UUID tenantId) {
        EclSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(EclSettings::new);
        List<Parameter> parameters = parameterRepository.findByTenantIdOrderByStage(tenantId).stream()
                .map(p -> new Parameter(p.getProductId(), p.getStage(), p.getPdPercent(), p.getLgdPercent())).toList();
        List<Scenario> scenarios = scenarioRepository.findByTenantIdOrderByName(tenantId).stream()
                .map(x -> new Scenario(x.getName(), x.getWeightPercent(), x.getPdMultiplier(), x.getLgdMultiplier())).toList();
        return new Settings(s.isEnabled(), s.getStage2Dpd(), s.getStage3Dpd(), s.getAllowanceAccount(), s.getExpenseAccount(),
                parameters.isEmpty() ? DEFAULT_PARAMETERS : parameters, scenarios.isEmpty() ? DEFAULT_SCENARIOS : scenarios);
    }

    @Transactional
    public Settings updateSettings(Settings r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r.stage2Dpd() < 0 || r.stage3Dpd() <= r.stage2Dpd()) {
            throw new AfriException("Stage 3 needs more days past due than stage 2", ResponseEnum.VALIDATION_ERROR);
        }
        String allowance = blank(r.allowanceAccount()) ? "1290" : r.allowanceAccount().trim();
        String expense = blank(r.expenseAccount()) ? "5200" : r.expenseAccount().trim();
        glAccountDirectory.postingProblem(tenantId, allowance, AccountType.ASSET).ifPresent(p -> {
            throw new AfriException("Allowance account: " + p, ResponseEnum.VALIDATION_ERROR);
        });
        glAccountDirectory.postingProblem(tenantId, expense, AccountType.EXPENSE).ifPresent(p -> {
            throw new AfriException("Expense account: " + p, ResponseEnum.VALIDATION_ERROR);
        });
        List<Parameter> parameters = r.parameters() == null || r.parameters().isEmpty() ? DEFAULT_PARAMETERS : r.parameters();
        Set<String> seen = new HashSet<>();
        for (Parameter p : parameters) {
            if (p.stage() < 1 || p.stage() > 3) throw new AfriException("Stages are 1, 2 and 3", ResponseEnum.VALIDATION_ERROR);
            if (!percent(p.pdPercent()) || !percent(p.lgdPercent())) {
                throw new AfriException("PD and LGD are percentages from 0 to 100", ResponseEnum.VALIDATION_ERROR);
            }
            if (!seen.add(p.productId() + "|" + p.stage())) {
                throw new AfriException("Stage " + p.stage() + " is given twice for the same product", ResponseEnum.VALIDATION_ERROR);
            }
        }
        for (int stage = 1; stage <= 3; stage++) {
            if (!seen.contains("null|" + stage)) {
                throw new AfriException("Give the default PD and LGD (no product) for stage " + stage, ResponseEnum.VALIDATION_ERROR);
            }
        }
        List<Scenario> scenarios = r.scenarios() == null || r.scenarios().isEmpty() ? DEFAULT_SCENARIOS : r.scenarios();
        BigDecimal weights = BigDecimal.ZERO;
        Set<String> names = new HashSet<>();
        for (Scenario x : scenarios) {
            if (blank(x.name()) || !names.add(x.name().trim().toUpperCase())) {
                throw new AfriException("Each scenario needs its own name", ResponseEnum.VALIDATION_ERROR);
            }
            if (x.weightPercent() == null || x.weightPercent().signum() < 0 || x.pdMultiplier() == null || x.pdMultiplier().signum() <= 0
                    || x.lgdMultiplier() == null || x.lgdMultiplier().signum() <= 0) {
                throw new AfriException("Scenario " + x.name() + ": weight from 0 and multipliers above 0", ResponseEnum.VALIDATION_ERROR);
            }
            weights = weights.add(x.weightPercent());
        }
        if (weights.compareTo(HUNDRED) != 0) {
            throw new AfriException("Scenario weights add up to " + weights.stripTrailingZeros().toPlainString() + "%, not 100%", ResponseEnum.VALIDATION_ERROR);
        }
        EclSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            EclSettings fresh = new EclSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        boolean turnedOn = r.enabled() && !s.isEnabled();
        s.setEnabled(r.enabled());
        s.setStage2Dpd(r.stage2Dpd());
        s.setStage3Dpd(r.stage3Dpd());
        s.setAllowanceAccount(allowance);
        s.setExpenseAccount(expense);
        s.setUpdatedBy(ctx.userId());
        settingsRepository.save(s);
        parameterRepository.deleteByTenantId(tenantId);
        scenarioRepository.deleteByTenantId(tenantId);
        parameterRepository.flush();
        for (Parameter p : parameters) {
            EclParameter e = new EclParameter();
            e.setTenantId(tenantId);
            e.setProductId(p.productId());
            e.setStage(p.stage());
            e.setPdPercent(p.pdPercent());
            e.setLgdPercent(p.lgdPercent());
            e.setCreatedBy(ctx.userId());
            parameterRepository.save(e);
        }
        for (Scenario x : scenarios) {
            EclScenario e = new EclScenario();
            e.setTenantId(tenantId);
            e.setName(x.name().trim().toUpperCase());
            e.setWeightPercent(x.weightPercent());
            e.setPdMultiplier(x.pdMultiplier());
            e.setLgdMultiplier(x.lgdMultiplier());
            e.setCreatedBy(ctx.userId());
            scenarioRepository.save(e);
        }
        if (turnedOn) log.info("IFRS 9 ECL turned on for tenant {} by {}: the regulatory provision now posts to the regulatory book", tenantId, ctx.userId());
        return settings(tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean enabled(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).map(EclSettings::isEnabled).orElse(false);
    }

    // ---------------------------------------------------------------- runs

    @Transactional
    public RunView run(RunRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate asOf = r == null || r.asOf() == null ? LocalDate.now() : r.asOf();
        if (asOf.isAfter(LocalDate.now())) throw new AfriException("A run cannot be dated in the future", ResponseEnum.VALIDATION_ERROR);
        return view(calculate(tenantId, asOf, ctx.userId()));
    }

    @Override
    @Transactional
    public String monthEnd(UUID tenantId, LocalDate date, UUID actorId) {
        if (!enabled(tenantId)) return null;
        EclRun run = calculate(tenantId, date, actorId);
        return "ECL run " + run.getRunNo() + ": " + run.getLoans() + " loan(s), ECL " + plain(run.totalEcl()) + " " + run.getBaseCurrency()
                + " waits for approval";
    }

    /** Stages and measures every active loan as of the date; runs not yet approved are superseded. */
    EclRun calculate(UUID tenantId, LocalDate asOf, UUID actorId) {
        EclSettings s = settingsRepository.findByTenantId(tenantId).filter(EclSettings::isEnabled)
                .orElseThrow(() -> new AfriException("Turn on IFRS 9 ECL in the ECL settings first", ResponseEnum.VALIDATION_ERROR));
        EclRun previous = runRepository.findFirstByTenantIdAndStatusOrderByAsOfDescApprovedAtDesc(tenantId, EclRunStatus.APPROVED).orElse(null);
        if (previous != null && asOf.isBefore(previous.getAsOf())) {
            throw new AfriException("Run " + previous.getRunNo() + " as of " + previous.getAsOf() + " is already approved; a run cannot be earlier",
                    ResponseEnum.VALIDATION_ERROR);
        }
        for (EclRun open : runRepository.findByTenantIdAndStatus(tenantId, EclRunStatus.CALCULATED)) {
            open.setStatus(EclRunStatus.SUPERSEDED);
            runRepository.save(open);
        }
        Settings used = settings(tenantId);
        String base = baseCurrency(tenantId);
        int scale = scale(base);
        Map<String, EclModel.PdLgd> parameters = new HashMap<>();
        used.parameters().forEach(p -> parameters.put(p.productId() + "|" + p.stage(), new EclModel.PdLgd(p.pdPercent(), p.lgdPercent())));
        List<EclModel.Scenario> scenarios = used.scenarios().stream().map(x -> new EclModel.Scenario(x.name(),
                x.weightPercent().divide(HUNDRED, MC), x.pdMultiplier(), x.lgdMultiplier())).toList();
        Map<UUID, Set<LoanFlag.Kind>> flags = new HashMap<>();
        flagRepository.findByTenantIdAndClearedAtIsNullOrderByCreatedAtDesc(tenantId)
                .forEach(f -> flags.computeIfAbsent(f.getLoanId(), k -> EnumSet.noneOf(LoanFlag.Kind.class)).add(f.getKind()));
        Map<UUID, Integer> previousStage = previous == null ? Map.of() : resultRepository.findByRunId(previous.getId()).stream()
                .collect(Collectors.toMap(EclResult::getLoanId, EclResult::getStage, (a, b) -> a));

        EclRun run = new EclRun();
        run.setTenantId(tenantId);
        run.setRunNo(DocumentNumbers.next("ECL", no -> runRepository.existsByTenantIdAndRunNo(tenantId, no)));
        run.setAsOf(asOf);
        run.setStatus(EclRunStatus.CALCULATED);
        run.setBaseCurrency(base);
        run.setPreviousRunId(previous == null ? null : previous.getId());
        run.setParametersUsed(JSON.writeValueAsString(used));
        run.setCreatedBy(actorId);
        run = runRepository.save(run);

        Map<String, BigDecimal> rates = new HashMap<>();
        List<EclResult> batch = new ArrayList<>();
        BigDecimal ead = BigDecimal.ZERO, ecl = BigDecimal.ZERO;
        int loans = 0;
        for (LoanPortfolio.LoanPosition l : loanPortfolio.activeLoans(tenantId)) {
            BigDecimal exposure = l.principalOutstanding().add(l.interestReceivable());
            if (!l.currency().equals(base)) {
                BigDecimal rate = rates.computeIfAbsent(l.currency(), c -> fxRates.mid(asOf, c, base));
                exposure = exposure.multiply(rate, MC);
            }
            exposure = exposure.setScale(scale, RoundingMode.HALF_UP);
            EclModel.Staged staged = EclModel.stage(l.dpd(), flags.getOrDefault(l.loanId(), Set.of()), s.getStage2Dpd(), s.getStage3Dpd());
            EclModel.PdLgd p = parameters.getOrDefault(l.productId() + "|" + staged.stage(), parameters.get("null|" + staged.stage()));
            EclModel.Measure m = EclModel.measure(staged.stage(), exposure, p, scenarios, EclModel.remainingMonths(asOf, l.maturityDate()), scale);
            EclResult x = new EclResult();
            x.setRunId(run.getId());
            x.setTenantId(tenantId);
            x.setLoanId(l.loanId());
            x.setLoanNo(l.loanNo());
            x.setBranchId(l.branchId());
            x.setProductId(l.productId());
            x.setCurrency(l.currency());
            x.setDpd(l.dpd());
            x.setStage(staged.stage());
            x.setPreviousStage(previousStage.get(l.loanId()));
            x.setStageReason(staged.reason());
            x.setHorizonMonths(m.horizonMonths());
            x.setEad(exposure);
            x.setPd(m.pd());
            x.setPd12(m.pd12());
            x.setLgd(m.lgd());
            x.setEcl(m.ecl());
            batch.add(x);
            ead = ead.add(exposure);
            ecl = ecl.add(m.ecl());
            loans++;
            if (batch.size() == SAVE_BATCH) {
                resultRepository.saveAll(batch);
                batch.clear();
            }
        }
        resultRepository.saveAll(batch);
        run.setLoans(loans);
        run.setEad(ead);
        run.setModelledEcl(ecl);
        // overlays carry on until they expire
        if (previous != null) {
            for (EclOverlay o : overlayRepository.findByRunIdOrderByCreatedAt(previous.getId())) {
                if (!o.getExpiresOn().isAfter(asOf)) continue;
                EclOverlay c = new EclOverlay();
                c.setRunId(run.getId());
                c.setTenantId(tenantId);
                c.setBranchId(o.getBranchId());
                c.setProductId(o.getProductId());
                c.setStage(o.getStage());
                c.setAmount(o.getAmount());
                c.setReason(o.getReason());
                c.setExpiresOn(o.getExpiresOn());
                c.setCarriedFromId(o.getCarriedFromId() != null ? o.getCarriedFromId() : o.getId());
                c.setCreatedBy(o.getCreatedBy());
                overlayRepository.save(c);
            }
        }
        refreshOverlayTotal(run);
        log.info("ECL run {} for tenant {} as of {}: {} loans, EAD {}, ECL {}", run.getRunNo(), tenantId, asOf, loans, ead, run.totalEcl());
        return runRepository.save(run);
    }

    @Transactional(readOnly = true)
    public List<EclRun> runs(AuthContext ctx) {
        return runRepository.findTop36ByTenantIdOrderByAsOfDescCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public RunView get(UUID runId, AuthContext ctx) {
        return view(find(runId, ctx));
    }

    /** W-63 drill-down: loan-level stage, PD, LGD, EAD and ECL; largest ECL first. */
    @Transactional(readOnly = true)
    public Page<EclResult> results(UUID runId, Integer stage, UUID branchId, Pageable pageable, AuthContext ctx) {
        return resultRepository.search(find(runId, ctx).getId(), stage, branchId, pageable);
    }

    @Transactional
    public RunView addOverlay(UUID runId, OverlayRequest r, AuthContext ctx) {
        EclRun run = findCalculated(runId, ctx);
        if (r.amount() == null || r.amount().signum() == 0) throw new AfriException("Give the overlay amount", ResponseEnum.VALIDATION_ERROR);
        if (blank(r.reason())) throw new AfriException("An overlay needs a reason", ResponseEnum.VALIDATION_ERROR);
        if (r.expiresOn() == null) throw new AfriException("An overlay needs an expiry date", ResponseEnum.VALIDATION_ERROR);
        if (!r.expiresOn().isAfter(run.getAsOf())) {
            throw new AfriException("The overlay must expire after the run date " + run.getAsOf(), ResponseEnum.VALIDATION_ERROR);
        }
        if (r.stage() != null && (r.stage() < 1 || r.stage() > 3)) throw new AfriException("Stages are 1, 2 and 3", ResponseEnum.VALIDATION_ERROR);
        EclOverlay o = new EclOverlay();
        o.setRunId(run.getId());
        o.setTenantId(run.getTenantId());
        o.setBranchId(r.branchId());
        o.setProductId(r.productId());
        o.setStage(r.stage());
        o.setAmount(r.amount().setScale(scale(run.getBaseCurrency()), RoundingMode.HALF_UP));
        o.setReason(r.reason().trim());
        o.setExpiresOn(r.expiresOn());
        o.setCreatedBy(ctx.userId());
        overlayRepository.save(o);
        refreshOverlayTotal(run);
        runRepository.save(run);
        return view(run);
    }

    @Transactional
    public RunView removeOverlay(UUID runId, UUID overlayId, AuthContext ctx) {
        EclRun run = findCalculated(runId, ctx);
        EclOverlay o = overlayRepository.findByIdAndRunId(overlayId, run.getId())
                .orElseThrow(() -> new AfriException("Overlay not found", ResponseEnum.NOT_FOUND));
        overlayRepository.delete(o);
        overlayRepository.flush();
        refreshOverlayTotal(run);
        runRepository.save(run);
        return view(run);
    }

    /** The finance manager's approval: the IFRS-book allowance of each branch is brought to the run's figure. */
    @Transactional
    public RunView approve(UUID runId, String comment, AuthContext ctx) {
        EclRun run = findCalculated(runId, ctx);
        AccessChangeRequest.requireDifferent(run.getCreatedBy(), ctx.userId());
        List<EclOverlay> overlays = overlayRepository.findByRunIdOrderByCreatedAt(run.getId());
        for (EclOverlay o : overlays) {
            if (o.getCarriedFromId() == null && Objects.equals(o.getCreatedBy(), ctx.userId())) {
                throw new AfriException("You entered an overlay on this run; another finance manager approves it", ResponseEnum.FORBIDDEN);
            }
        }
        EclSettings s = settingsRepository.findByTenantId(run.getTenantId()).orElseThrow();
        List<BranchAllowance> branches = branchAllowances(run, s, overlays);
        for (BranchAllowance b : branches) {
            if (b.required().signum() < 0) {
                throw new AfriException("Overlays take branch " + b.branchId() + " below zero (" + plain(b.required()) + ")", ResponseEnum.VALIDATION_ERROR);
            }
        }
        List<PostingService.Line> lines = new ArrayList<>();
        BigDecimal change = BigDecimal.ZERO;
        for (BranchAllowance b : branches) {
            if (b.change().signum() > 0) {
                lines.add(PostingService.Line.debit(s.getExpenseAccount(), b.branchId(), b.change()));
                lines.add(PostingService.Line.credit(s.getAllowanceAccount(), b.branchId(), b.change()));
            } else if (b.change().signum() < 0) {
                lines.add(PostingService.Line.debit(s.getAllowanceAccount(), b.branchId(), b.change().negate()));
                lines.add(PostingService.Line.credit(s.getExpenseAccount(), b.branchId(), b.change().negate()));
            }
            change = change.add(b.change());
        }
        if (!lines.isEmpty()) {
            JournalResponse j = postingService.post(new PostingService.Posting(run.getTenantId(), "ECL:" + run.getId(), "ECL_ALLOWANCE", run.getAsOf(),
                    "IFRS 9 expected credit loss " + run.getRunNo() + " as of " + run.getAsOf(), run.getBaseCurrency(), lines, ctx.userId(), Book.IFRS));
            run.setJournalEntryId(j.getId());
        }
        run.setStatus(EclRunStatus.APPROVED);
        run.setApprovedBy(ctx.userId());
        run.setApprovedAt(LocalDateTime.now());
        run.setReviewComment(blank(comment) ? null : comment.trim());
        runRepository.save(run);
        loanPortfolio.recordIfrs9Stages(run.getTenantId(), resultRepository.findByRunId(run.getId()).stream()
                .collect(Collectors.toMap(EclResult::getLoanId, EclResult::getStage, (a, b) -> a)));
        log.info("ECL run {} approved by {}: allowance {} (change {}) posted to the IFRS book", run.getRunNo(), ctx.userId(),
                plain(run.totalEcl()), plain(change));
        return view(run);
    }

    @Transactional
    public RunView reject(UUID runId, String comment, AuthContext ctx) {
        EclRun run = findCalculated(runId, ctx);
        if (blank(comment)) throw new AfriException("Say why the run is rejected", ResponseEnum.VALIDATION_ERROR);
        run.setStatus(EclRunStatus.REJECTED);
        run.setApprovedBy(ctx.userId());
        run.setApprovedAt(LocalDateTime.now());
        run.setReviewComment(comment.trim());
        runRepository.save(run);
        return view(run);
    }

    // ---------------------------------------------------------------- loan flags

    @Transactional(readOnly = true)
    public List<LoanFlag> flags(AuthContext ctx) {
        return flagRepository.findByTenantIdAndClearedAtIsNullOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional
    public LoanFlag flag(FlagRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r.loanId() == null || r.kind() == null) throw new AfriException("Give the loan and the flag", ResponseEnum.VALIDATION_ERROR);
        if (blank(r.reason())) throw new AfriException("Give the reason for the flag", ResponseEnum.VALIDATION_ERROR);
        LoanPortfolio.LoanSummary loan = loanPortfolio.summary(tenantId, r.loanId())
                .orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (flagRepository.existsByTenantIdAndLoanIdAndKindAndClearedAtIsNull(tenantId, r.loanId(), r.kind())) {
            throw new AfriException(loan.loanNo() + " is already flagged " + r.kind(), ResponseEnum.VALIDATION_ERROR);
        }
        LoanFlag f = new LoanFlag();
        f.setTenantId(tenantId);
        f.setLoanId(r.loanId());
        f.setLoanNo(loan.loanNo());
        f.setKind(r.kind());
        f.setReason(r.reason().trim());
        f.setCreatedBy(ctx.userId());
        return flagRepository.save(f);
    }

    @Transactional
    public LoanFlag clearFlag(UUID flagId, String reason, AuthContext ctx) {
        LoanFlag f = flagRepository.findByIdAndTenantId(flagId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Flag not found", ResponseEnum.NOT_FOUND));
        if (f.getClearedAt() != null) throw new AfriException("The flag is already cleared", ResponseEnum.VALIDATION_ERROR);
        if (blank(reason)) throw new AfriException("Give the reason for clearing the flag", ResponseEnum.VALIDATION_ERROR);
        f.setClearedBy(ctx.userId());
        f.setClearedAt(LocalDateTime.now());
        f.setClearReason(reason.trim());
        return flagRepository.save(f);
    }

    // ---------------------------------------------------------------- back-test (BP-62)

    /**
     * Loans in stage 1 or 2 at an approved run, and how many were in stage 3 at a later approved run, against the
     * 12-month PD the base run gave them scaled to the months between the runs.
     */
    @Transactional(readOnly = true)
    public Backtest backtest(UUID baseRunId, UUID compareRunId, AuthContext ctx) {
        EclRun base = find(baseRunId, ctx);
        EclRun compare = compareRunId != null ? find(compareRunId, ctx)
                : runRepository.findFirstByTenantIdAndStatusOrderByAsOfDescApprovedAtDesc(base.getTenantId(), EclRunStatus.APPROVED).orElse(base);
        if (base.getStatus() != EclRunStatus.APPROVED || compare.getStatus() != EclRunStatus.APPROVED) {
            throw new AfriException("Back-tests compare approved runs", ResponseEnum.VALIDATION_ERROR);
        }
        if (!compare.getAsOf().isAfter(base.getAsOf())) {
            throw new AfriException("The later run must be after " + base.getAsOf(), ResponseEnum.VALIDATION_ERROR);
        }
        int months = (int) Math.max(1, ChronoUnit.MONTHS.between(base.getAsOf(), compare.getAsOf()));
        Map<UUID, Integer> later = resultRepository.findByRunId(compare.getId()).stream()
                .collect(Collectors.toMap(EclResult::getLoanId, EclResult::getStage, (a, b) -> a));
        Map<List<Object>, List<EclResult>> groups = resultRepository.findByRunId(base.getId()).stream().filter(x -> x.getStage() < 3)
                .collect(Collectors.groupingBy(x -> Arrays.asList(x.getStage(), x.getProductId()), LinkedHashMap::new, Collectors.toList()));
        List<BacktestRow> rows = new ArrayList<>();
        groups.forEach((key, list) -> {
            int defaults = (int) list.stream().filter(x -> Integer.valueOf(3).equals(later.get(x.getLoanId()))).count();
            double predicted = list.stream().mapToDouble(x -> 1 - Math.pow(1 - x.getPd12().doubleValue(), months / 12.0)).average().orElse(0);
            rows.add(new BacktestRow((Integer) key.get(0), (UUID) key.get(1), list.size(), defaults,
                    BigDecimal.valueOf(defaults * 100.0 / list.size()).setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.valueOf(predicted * 100).setScale(2, RoundingMode.HALF_UP)));
        });
        rows.sort(Comparator.comparingInt(BacktestRow::stage));
        return new Backtest(base.getRunNo(), base.getAsOf(), compare.getRunNo(), compare.getAsOf(), months, rows);
    }

    // ---------------------------------------------------------------- views

    private RunView view(EclRun run) {
        List<EclResult> results = resultRepository.findByRunId(run.getId());
        Map<Integer, List<EclResult>> byStage = results.stream().collect(Collectors.groupingBy(EclResult::getStage, TreeMap::new, Collectors.toList()));
        List<StageRow> stages = new ArrayList<>();
        for (int stage = 1; stage <= 3; stage++) {
            List<EclResult> in = byStage.getOrDefault(stage, List.of());
            BigDecimal ead = sum(in, EclResult::getEad), ecl = sum(in, EclResult::getEcl);
            stages.add(new StageRow(stage, in.size(), ead, ecl,
                    ead.signum() == 0 ? BigDecimal.ZERO : ecl.multiply(HUNDRED).divide(ead, 2, RoundingMode.HALF_UP)));
        }
        EclRun previous = run.getPreviousRunId() == null ? null : runRepository.findById(run.getPreviousRunId()).orElse(null);
        Map<UUID, EclResult> before = previous == null ? Map.of() : resultRepository.findByRunId(previous.getId()).stream()
                .collect(Collectors.toMap(EclResult::getLoanId, x -> x, (a, b) -> a));
        BigDecimal newLoans = BigDecimal.ZERO, transfers = BigDecimal.ZERO, remeasured = BigDecimal.ZERO;
        Map<List<Integer>, Integer> moves = new LinkedHashMap<>();
        Set<UUID> now = new HashSet<>();
        for (EclResult x : results) {
            now.add(x.getLoanId());
            EclResult b = before.get(x.getLoanId());
            if (b == null) newLoans = newLoans.add(x.getEcl());
            else if (b.getStage() != x.getStage()) transfers = transfers.add(x.getEcl().subtract(b.getEcl()));
            else remeasured = remeasured.add(x.getEcl().subtract(b.getEcl()));
            moves.merge(Arrays.asList(b == null ? null : b.getStage(), x.getStage()), 1, Integer::sum);
        }
        BigDecimal derecognised = before.values().stream().filter(b -> !now.contains(b.getLoanId())).map(EclResult::getEcl)
                .reduce(BigDecimal.ZERO, BigDecimal::add).negate();
        BigDecimal opening = previous == null ? BigDecimal.ZERO : previous.totalEcl();
        BigDecimal overlayChange = run.getOverlayTotal().subtract(previous == null ? BigDecimal.ZERO : previous.getOverlayTotal());
        Movement movement = new Movement(opening, newLoans, derecognised, transfers, remeasured, overlayChange, run.totalEcl());
        List<Migration> migration = moves.entrySet().stream().filter(e -> !Objects.equals(e.getKey().get(0), e.getKey().get(1)))
                .map(e -> new Migration(e.getKey().get(0), e.getKey().get(1), e.getValue())).toList();
        List<EclOverlay> overlays = overlayRepository.findByRunIdOrderByCreatedAt(run.getId());
        EclSettings s = settingsRepository.findByTenantId(run.getTenantId()).orElseGet(EclSettings::new);
        List<BranchAllowance> branches = run.getStatus() == EclRunStatus.CALCULATED ? branchAllowances(run, s, overlays) : List.of();
        return new RunView(run, run.totalEcl(), previous == null ? null : previous.getRunNo(), stages, movement, migration,
                JSON.readValue(run.getParametersUsed(), Settings.class), overlays, branches);
    }

    /** Required allowance per branch (modelled ECL plus overlays), what the IFRS book holds and the difference to post. */
    private List<BranchAllowance> branchAllowances(EclRun run, EclSettings s, List<EclOverlay> overlays) {
        List<EclResult> results = resultRepository.findByRunId(run.getId());
        int scale = scale(run.getBaseCurrency());
        Map<UUID, BigDecimal> required = new TreeMap<>();
        results.forEach(x -> required.merge(x.getBranchId(), x.getEcl(), BigDecimal::add));
        for (EclOverlay o : overlays) {
            if (o.getBranchId() != null) {
                required.merge(o.getBranchId(), o.getAmount(), BigDecimal::add);
                continue;
            }
            // spread over the branches by their ECL in the overlay's scope (by exposure when that ECL is nil)
            Map<UUID, BigDecimal> weights = new TreeMap<>(), exposure = new TreeMap<>();
            results.stream().filter(x -> (o.getProductId() == null || o.getProductId().equals(x.getProductId()))
                    && (o.getStage() == null || o.getStage() == x.getStage())).forEach(x -> {
                weights.merge(x.getBranchId(), x.getEcl(), BigDecimal::add);
                exposure.merge(x.getBranchId(), x.getEad(), BigDecimal::add);
            });
            if (weights.isEmpty()) {
                throw new AfriException("Overlay \"" + o.getReason() + "\" matches no loan in this run", ResponseEnum.VALIDATION_ERROR);
            }
            boolean nil = weights.values().stream().allMatch(w -> w.signum() == 0);
            EclModel.allocate(o.getAmount(), nil ? exposure : weights, scale).forEach((b, a) -> required.merge(b, a, BigDecimal::add));
        }
        Map<UUID, BigDecimal> held = new TreeMap<>();
        ledgerBalances.balanceByBranch(run.getTenantId(), s.getAllowanceAccount(), Book.IFRS)
                .forEach((b, net) -> { if (b != null) held.put(b, net.negate()); }); // the allowance is a credit
        Set<UUID> all = new TreeSet<>(required.keySet());
        all.addAll(held.keySet());
        List<BranchAllowance> out = new ArrayList<>();
        for (UUID b : all) {
            BigDecimal r = required.getOrDefault(b, BigDecimal.ZERO), h = held.getOrDefault(b, BigDecimal.ZERO);
            out.add(new BranchAllowance(b, r, h, r.subtract(h)));
        }
        return out;
    }

    private void refreshOverlayTotal(EclRun run) {
        run.setOverlayTotal(overlayRepository.findByRunIdOrderByCreatedAt(run.getId()).stream().map(EclOverlay::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private EclRun find(UUID runId, AuthContext ctx) {
        return runRepository.findByIdAndTenantId(runId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("ECL run not found", ResponseEnum.NOT_FOUND));
    }

    private EclRun findCalculated(UUID runId, AuthContext ctx) {
        EclRun run = find(runId, ctx);
        if (run.getStatus() != EclRunStatus.CALCULATED) {
            throw new AfriException("Run " + run.getRunNo() + " is " + run.getStatus() + "; only a calculated run can change", ResponseEnum.VALIDATION_ERROR);
        }
        return run;
    }

    private String baseCurrency(UUID tenantId) {
        String c = tenantService.getSettings(tenantId).getBaseCurrency();
        if (c == null) throw new AfriException("The institution has no base currency set", ResponseEnum.VALIDATION_ERROR);
        return c;
    }

    static int scale(String currency) {
        try {
            return Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            return 2;
        }
    }

    private static BigDecimal sum(List<EclResult> rows, java.util.function.Function<EclResult, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean percent(BigDecimal v) {
        return v != null && v.signum() >= 0 && v.compareTo(HUNDRED) <= 0;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String plain(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("IFRS 9 runs are for an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }
}
