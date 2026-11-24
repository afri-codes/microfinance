package tz.com.microfinace.ecl.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.ecl.dto.EclDtos;
import tz.com.microfinace.ecl.entities.*;
import tz.com.microfinace.ecl.repositories.*;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EclServiceTest {
    private final UUID tenantId = UUID.randomUUID(), branch = UUID.randomUUID(), product = UUID.randomUUID();
    private final AuthContext analyst = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final LocalDate today = LocalDate.now();

    private final EclSettingsRepository settingsRepository = mock(EclSettingsRepository.class);
    private final EclParameterRepository parameterRepository = mock(EclParameterRepository.class);
    private final EclScenarioRepository scenarioRepository = mock(EclScenarioRepository.class);
    private final EclRunRepository runRepository = mock(EclRunRepository.class);
    private final EclResultRepository resultRepository = mock(EclResultRepository.class);
    private final EclOverlayRepository overlayRepository = mock(EclOverlayRepository.class);
    private final LoanFlagRepository flagRepository = mock(LoanFlagRepository.class);
    private final LoanPortfolio loanPortfolio = mock(LoanPortfolio.class);
    private final LedgerBalances ledgerBalances = mock(LedgerBalances.class);
    private final PostingService postingService = mock(PostingService.class);
    private final TenantService tenantService = mock(TenantService.class);

    private final Map<UUID, EclRun> runs = new LinkedHashMap<>();
    private final Map<UUID, EclResult> results = new LinkedHashMap<>();
    private final Map<UUID, EclOverlay> overlays = new LinkedHashMap<>();
    private final Map<UUID, LoanFlag> flags = new LinkedHashMap<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();
    private final List<LoanPortfolio.LoanPosition> loans = new ArrayList<>();
    private final EclSettings settings = new EclSettings();
    private EclService service;

    @BeforeEach
    void setUp() {
        settings.setTenantId(tenantId);
        settings.setEnabled(true);
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.of(settings));
        when(parameterRepository.findByTenantIdOrderByStage(tenantId)).thenReturn(List.of());
        when(scenarioRepository.findByTenantIdOrderByName(tenantId)).thenReturn(List.of());
        TenantSettingsDto ts = new TenantSettingsDto();
        ts.setBaseCurrency("TZS");
        when(tenantService.getSettings(tenantId)).thenReturn(ts);
        store(runRepository, runs);
        when(runRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(runs.get(inv.getArgument(0))));
        when(runRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(runs.get(inv.getArgument(0))));
        when(runRepository.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> runs.values().stream()
                .filter(r -> r.getStatus() == inv.getArgument(1)).toList());
        when(runRepository.findFirstByTenantIdAndStatusOrderByAsOfDescApprovedAtDesc(eq(tenantId), any())).thenAnswer(inv -> runs.values().stream()
                .filter(r -> r.getStatus() == inv.getArgument(1)).reduce((a, b) -> b));
        when(resultRepository.saveAll(any())).thenAnswer(inv -> {
            for (EclResult r : (Iterable<EclResult>) inv.getArgument(0)) save(results, r);
            return inv.getArgument(0);
        });
        when(resultRepository.findByRunId(any())).thenAnswer(inv -> results.values().stream().filter(r -> r.getRunId().equals(inv.getArgument(0))).toList());
        store(overlayRepository, overlays);
        when(overlayRepository.findByRunIdOrderByCreatedAt(any())).thenAnswer(inv -> overlays.values().stream()
                .filter(o -> o.getRunId().equals(inv.getArgument(0))).toList());
        store(flagRepository, flags);
        when(flagRepository.findByTenantIdAndClearedAtIsNullOrderByCreatedAtDesc(tenantId)).thenAnswer(inv -> flags.values().stream()
                .filter(f -> f.getClearedAt() == null).toList());
        when(loanPortfolio.activeLoans(tenantId)).thenAnswer(inv -> loans);
        when(loanPortfolio.summary(eq(tenantId), any())).thenAnswer(inv -> loans.stream().filter(l -> l.loanId().equals(inv.getArgument(1))).findFirst()
                .map(l -> new LoanPortfolio.LoanSummary(l.loanId(), l.loanNo(), null, l.currency(), l.principalOutstanding(), null, null)));
        when(ledgerBalances.balanceByBranch(eq(tenantId), eq("1290"), eq(Book.IFRS))).thenReturn(Map.of(branch, new BigDecimal("-10000")));
        when(postingService.post(any())).thenAnswer(inv -> {
            postings.add(inv.getArgument(0));
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            return j;
        });
        service = new EclService(settingsRepository, parameterRepository, scenarioRepository, runRepository, resultRepository, overlayRepository,
                flagRepository, loanPortfolio, ledgerBalances, postingService, mock(GlAccountDirectory.class), mock(FxRates.class), tenantService);
    }

    @Test
    void stagingFollowsDaysPastDueAndFlags() {
        assertThat(EclModel.stage(0, Set.of(), 30, 90).stage()).isEqualTo(1);
        assertThat(EclModel.stage(30, Set.of(), 30, 90).stage()).isEqualTo(1);
        assertThat(EclModel.stage(31, Set.of(), 30, 90)).isEqualTo(new EclModel.Staged(2, "DPD 31 > 30"));
        assertThat(EclModel.stage(0, Set.of(LoanFlag.Kind.RESTRUCTURED), 30, 90).stage()).isEqualTo(2);
        assertThat(EclModel.stage(0, Set.of(LoanFlag.Kind.WATCH_LIST), 30, 90).stage()).isEqualTo(2);
        assertThat(EclModel.stage(91, Set.of(), 30, 90).stage()).isEqualTo(3);
        assertThat(EclModel.stage(5, Set.of(LoanFlag.Kind.LEGAL), 30, 90).stage()).isEqualTo(3);
    }

    @Test
    void lifetimeLossesExceedTwelveMonthLossesAndScenariosAreWeighted() {
        List<EclModel.Scenario> base = List.of(new EclModel.Scenario("BASE", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
        EclModel.PdLgd p = new EclModel.PdLgd(BigDecimal.TEN, BigDecimal.valueOf(50));
        BigDecimal ead = new BigDecimal("1000000");

        EclModel.Measure twelve = EclModel.measure(1, ead, p, base, 36, 2);
        EclModel.Measure lifetime = EclModel.measure(2, ead, p, base, 36, 2);
        assertThat(twelve.horizonMonths()).isEqualTo(12);
        assertThat(twelve.ecl()).isEqualByComparingTo("50000.00");           // 10% x 50% x 1,000,000
        assertThat(lifetime.horizonMonths()).isEqualTo(36);
        assertThat(lifetime.ecl()).isEqualByComparingTo("135500.00");        // (1 - 0.9^3) x 50% x 1,000,000
        assertThat(EclModel.measure(3, ead, p, base, 36, 2).ecl()).isEqualByComparingTo("500000.00"); // defaulted
        assertThat(EclModel.measure(1, ead, p, base, 6, 2).horizonMonths()).as("matures sooner").isEqualTo(6);

        List<EclModel.Scenario> weighted = List.of(new EclModel.Scenario("BASE", new BigDecimal("0.5"), BigDecimal.ONE, BigDecimal.ONE),
                new EclModel.Scenario("DOWNSIDE", new BigDecimal("0.5"), BigDecimal.valueOf(2), BigDecimal.ONE));
        assertThat(EclModel.measure(1, ead, p, weighted, 36, 2).ecl()).isEqualByComparingTo("75000.00"); // half 10%, half 20%
        assertThat(EclModel.allocate(new BigDecimal("100.00"), new LinkedHashMap<>(Map.of("a", BigDecimal.ONE, "b", BigDecimal.valueOf(2))), 2)
                .values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100.00");
    }

    @Test
    void aLoanAtDpd31MovesToStage2WithLifetimeEcl() {
        LoanPortfolio.LoanPosition loan = loan("LN-1", "1000000", 0);
        loans.add(loan);
        EclRun first = service.run(new EclDtos.RunRequest(today), analyst).run();
        service.approve(first.getId(), null, manager);
        assertThat(result(first, loan).getStage()).isEqualTo(1);
        assertThat(result(first, loan).getHorizonMonths()).isEqualTo(12);

        loans.set(0, withDpd(loan, 31));
        EclDtos.RunView second = service.run(new EclDtos.RunRequest(today), analyst);

        EclResult r = result(second.run(), loan);
        assertThat(r.getStage()).isEqualTo(2);
        assertThat(r.getPreviousStage()).isEqualTo(1);
        assertThat(r.getStageReason()).isEqualTo("DPD 31 > 30");
        assertThat(r.getHorizonMonths()).as("lifetime: the 24 months left").isEqualTo(24);
        assertThat(r.getEcl()).isGreaterThan(result(first, loan).getEcl());
        assertThat(second.migration()).containsExactly(new EclDtos.Migration(1, 2, 1));
        assertThat(second.movement().stageTransfers()).isEqualByComparingTo(r.getEcl().subtract(result(first, loan).getEcl()));
        assertThat(second.movement().closing()).isEqualByComparingTo(second.movement().opening().add(second.movement().stageTransfers()));
    }

    @Test
    void overlaysNeedAReasonAndAnExpiryAndApprovalPostsToTheIfrsBookOnly() {
        loans.add(loan("LN-1", "1000000", 0));
        loans.add(loan("LN-2", "500000", 95));
        EclRun run = service.run(new EclDtos.RunRequest(today), analyst).run();

        assertThatThrownBy(() -> service.addOverlay(run.getId(), new EclDtos.OverlayRequest(null, null, null, new BigDecimal("5000"), " ", today.plusMonths(3)), analyst))
                .hasMessageContaining("reason");
        assertThatThrownBy(() -> service.addOverlay(run.getId(), new EclDtos.OverlayRequest(null, null, null, new BigDecimal("5000"), "Drought in the region", null), analyst))
                .hasMessageContaining("expiry");
        EclDtos.RunView withOverlay = service.addOverlay(run.getId(),
                new EclDtos.OverlayRequest(null, null, 1, new BigDecimal("5000"), "Drought in the region", today.plusMonths(3)), analyst);
        assertThat(withOverlay.totalEcl()).isEqualByComparingTo(run.getModelledEcl().add(new BigDecimal("5000")));

        assertThatThrownBy(() -> service.approve(run.getId(), null, analyst)).hasMessage("You cannot approve a change you made");
        EclDtos.RunView approved = service.approve(run.getId(), "Reviewed", manager);

        assertThat(approved.run().getStatus()).isEqualTo(EclRunStatus.APPROVED);
        PostingService.Posting journal = postings.get(0);
        assertThat(journal.book()).isEqualTo(Book.IFRS);
        BigDecimal change = approved.totalEcl().subtract(new BigDecimal("10000")); // 10,000 already held in the IFRS book
        assertThat(journal.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("5200");
            assertThat(l.debit()).isEqualByComparingTo(change);
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1290");
            assertThat(l.credit()).isEqualByComparingTo(change);
        });
        verify(loanPortfolio).recordIfrs9Stages(eq(tenantId), argThat(m -> m.containsValue(1) && m.containsValue(3)));

        // the overlay carries into the next run until it expires
        EclRun next = service.run(new EclDtos.RunRequest(today), analyst).run();
        assertThat(next.getOverlayTotal()).isEqualByComparingTo("5000");
    }

    @Test
    void flagsMoveLoansAndTheBacktestComparesDefaultsWithPredictions() {
        LoanPortfolio.LoanPosition a = loan("LN-1", "1000000", 0), b = loan("LN-2", "1000000", 0);
        loans.addAll(List.of(a, b));
        assertThatThrownBy(() -> service.flag(new EclDtos.FlagRequest(a.loanId(), LoanFlag.Kind.WATCH_LIST, ""), analyst)).hasMessageContaining("reason");
        service.flag(new EclDtos.FlagRequest(a.loanId(), LoanFlag.Kind.WATCH_LIST, "Business burnt down"), analyst);
        EclRun base = service.run(new EclDtos.RunRequest(today.minusMonths(12)), analyst).run();
        assertThat(result(base, a).getStage()).isEqualTo(2);
        assertThat(result(base, b).getStage()).isEqualTo(1);
        service.approve(base.getId(), null, manager);

        loans.set(1, withDpd(b, 120));
        EclRun later = service.run(new EclDtos.RunRequest(today), analyst).run();
        service.approve(later.getId(), null, manager);

        EclDtos.Backtest t = service.backtest(base.getId(), null, analyst);
        assertThat(t.months()).isEqualTo(12);
        assertThat(t.rows()).hasSize(2).anySatisfy(r -> {
            assertThat(r.stage()).isEqualTo(1);
            assertThat(r.defaults()).isEqualTo(1);
            assertThat(r.observedPercent()).isEqualByComparingTo("100.00");
            assertThat(r.predictedPercent()).isBetween(new BigDecimal("2"), new BigDecimal("5"));
        });
    }

    private LoanPortfolio.LoanPosition loan(String no, String principal, int dpd) {
        return new LoanPortfolio.LoanPosition(UUID.randomUUID(), no, branch, product, "TZS", "1210", "1220", new BigDecimal(principal), BigDecimal.ZERO,
                dpd, "2700", BigDecimal.ZERO, today.plusMonths(24), UUID.randomUUID());
    }

    private static LoanPortfolio.LoanPosition withDpd(LoanPortfolio.LoanPosition l, int dpd) {
        return new LoanPortfolio.LoanPosition(l.loanId(), l.loanNo(), l.branchId(), l.productId(), l.currency(), l.portfolioAccount(), l.receivableAccount(),
                l.principalOutstanding(), l.interestReceivable(), dpd, l.deferredFeeAccount(), l.deferredFees(), l.maturityDate(), l.customerId());
    }

    private EclResult result(EclRun run, LoanPortfolio.LoanPosition loan) {
        return results.values().stream().filter(r -> r.getRunId().equals(run.getId()) && r.getLoanId().equals(loan.loanId())).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static <T extends BaseEntity<UUID>> void store(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> save(map, (T) inv.getArgument(0)));
        doAnswer(inv -> map.remove(((T) inv.getArgument(0)).getId())).when(repo).delete(any());
    }

    private static <T extends BaseEntity<UUID>> T save(Map<UUID, T> map, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        map.put(e.getId(), e);
        return e;
    }
}
