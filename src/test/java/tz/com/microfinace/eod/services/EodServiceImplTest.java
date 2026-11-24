package tz.com.microfinace.eod.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.CashDirectory;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.eod.dto.ParReport;
import tz.com.microfinace.eod.entities.*;
import tz.com.microfinace.eod.repositories.*;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EodServiceImplTest {
    private final UUID tenantId = UUID.randomUUID();
    private final UUID mwanza = UUID.randomUUID(), arusha = UUID.randomUUID();
    private final AuthContext finance = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final LocalDate monthEnd = YearMonth.now().minusMonths(1).atEndOfMonth();

    private final Map<UUID, BusinessDay> days = new HashMap<>();
    private final Map<UUID, EodRun> runs = new HashMap<>();
    private final Map<UUID, ParSnapshot> snapshots = new LinkedHashMap<>();
    private final List<PostingService.Posting> forApproval = new ArrayList<>();
    private final List<String> openItems = new ArrayList<>();
    private final List<LoanPortfolio.LoanPosition> loans = new ArrayList<>();
    private final Map<String, BigDecimal> ledger = new HashMap<>();

    private final BusinessDayRepository businessDayRepository = mock(BusinessDayRepository.class);
    private final EodRunRepository runRepository = mock(EodRunRepository.class);
    private final EodSettingsRepository settingsRepository = mock(EodSettingsRepository.class);
    private final ParSnapshotRepository snapshotRepository = mock(ParSnapshotRepository.class);
    private final LoanPortfolio loanPortfolio = mock(LoanPortfolio.class);
    private final SavingsDirectory savingsDirectory = mock(SavingsDirectory.class);
    private final CashDirectory cashDirectory = mock(CashDirectory.class);
    private final LedgerBalances ledgerBalances = mock(LedgerBalances.class);
    private final EclRunner eclRunner = mock(EclRunner.class);
    private final PostingService postingService = mock(PostingService.class);
    private EodServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EodServiceImpl(businessDayRepository, runRepository, settingsRepository, snapshotRepository, loanPortfolio, savingsDirectory,
                cashDirectory, ledgerBalances, postingService, mock(GlAccountDirectory.class), mock(ApplicationEventPublisher.class),
                mock(PlatformTransactionManager.class), mock(tz.com.microfinace.accounting.services.FxRevaluation.class), eclRunner, mock(CollectionsRunner.class));
        store(businessDayRepository, days);
        when(businessDayRepository.findByTenantId(tenantId)).thenAnswer(inv -> days.values().stream().findFirst());
        when(runRepository.save(any())).thenAnswer(inv -> {
            EodRun r = inv.getArgument(0);
            EodRun copy = new EodRun(r.getTenantId(), r.getBusinessDate(), r.getStatus(), r.getAttempts(), r.getFinishedAt(),
                    new ArrayList<>(r.getSteps().stream().map(x -> new EodStep(x.getName(), x.getStatus(), x.getMessage(), x.getFinishedAt())).toList()));
            copy.setId(r.getId() != null ? r.getId() : UUID.randomUUID());
            runs.put(copy.getId(), copy);
            return copy;
        });
        when(runRepository.findByTenantIdAndBusinessDate(eq(tenantId), any())).thenAnswer(inv -> runs.values().stream()
                .filter(r -> r.getBusinessDate().equals(inv.getArgument(1))).findFirst());
        store(snapshotRepository, snapshots);
        doAnswer(inv -> snapshots.values().removeIf(s -> s.getSnapshotDate().equals(inv.getArgument(1)))).when(snapshotRepository).deleteSnapshot(any(), any());
        when(snapshotRepository.findByTenantIdAndSnapshotDate(eq(tenantId), any())).thenAnswer(inv -> snapshots.values().stream()
                .filter(s -> s.getSnapshotDate().equals(inv.getArgument(1))).toList());
        when(settingsRepository.findByTenantId(any())).thenReturn(Optional.empty());
        when(cashDirectory.openItems(any(), any())).thenAnswer(inv -> List.copyOf(openItems));
        when(savingsDirectory.openItems(any())).thenReturn(List.of());
        when(loanPortfolio.openItems(any())).thenReturn(List.of());
        when(loanPortfolio.runEndOfDay(any(), any(), any())).thenReturn(List.of());
        when(savingsDirectory.runEndOfDay(any(), any(), any())).thenReturn(List.of());
        when(loanPortfolio.activeLoans(tenantId)).thenAnswer(inv -> List.copyOf(loans));
        when(savingsDirectory.balancesByLedgerAccount(any())).thenReturn(Map.of("2110|TZS", new BigDecimal("500000")));
        when(savingsDirectory.interestPayableByLedgerAccount(any())).thenReturn(Map.of());
        when(ledgerBalances.balance(eq(tenantId), any(), isNull())).thenAnswer(inv -> ledger.getOrDefault(inv.getArgument(1), BigDecimal.ZERO));
        when(ledgerBalances.balanceIn(eq(tenantId), any(), isNull(), eq("TZS"))).thenAnswer(inv -> ledger.getOrDefault(inv.getArgument(1), BigDecimal.ZERO));
        when(ledgerBalances.balanced(tenantId)).thenReturn(true);
        when(postingService.submitForApproval(any())).thenAnswer(inv -> {
            forApproval.add(inv.getArgument(0));
            JournalResponse j = new JournalResponse();
            j.setEntryNo("JV-PROV");
            return j;
        });
        ledger.put("2110", new BigDecimal("-500000")); // savings are a credit balance
    }

    @Test
    void openItemsBlockTheDayAndClearingThemLetsItCloseInOrder() {
        LocalDate day = LocalDate.now().minusDays(2);
        openItems.add("till MWZ-T1 of " + day + " is still open");

        EodRun blocked = service.runDay(tenantId, day, finance.userId());

        assertThat(blocked.getStatus()).isEqualTo(EodRunStatus.BLOCKED);
        assertThat(blocked.getSteps().get(0).getMessage()).contains("MWZ-T1");
        verify(loanPortfolio, never()).runEndOfDay(any(), any(), any());

        openItems.clear();
        EodRun done = service.runDay(tenantId, day, finance.userId());

        assertThat(done.getStatus()).isEqualTo(EodRunStatus.COMPLETED);
        assertThat(done.getAttempts()).isEqualTo(2);
        assertThat(days.values().iterator().next().getLastClosedDate()).isEqualTo(day);
        assertThatThrownBy(() -> service.runDay(tenantId, day.plusDays(2), null)).hasMessageContaining("next day to close is " + day.plusDays(1));
        assertThatThrownBy(() -> service.runDay(tenantId, day.plusDays(1).plusDays(1).plusDays(5), null)).hasMessageContaining("next day to close");
    }

    @Test
    void aReconciliationBreakStopsTheDayAndARerunResumesWithoutRepeatingDoneSteps() {
        LocalDate day = LocalDate.now().minusDays(1);
        loans.add(position(mwanza, "1000000", 0));
        ledger.put("1210", new BigDecimal("990000"));

        EodRun failed = service.runDay(tenantId, day, null);

        assertThat(failed.getStatus()).isEqualTo(EodRunStatus.FAILED);
        EodStep reconciliation = failed.getSteps().stream().filter(s -> s.getName() == EodStepName.RECONCILIATION).findFirst().orElseThrow();
        assertThat(reconciliation.getMessage()).contains("loan portfolio 1210 (TZS): subledger 1000000.00, ledger 990000.00 (difference -10000.00)");

        ledger.put("1210", new BigDecimal("1000000")); // fixed with a journal
        assertThat(service.runDay(tenantId, day, null).getStatus()).isEqualTo(EodRunStatus.COMPLETED);
        verify(loanPortfolio, times(1)).runEndOfDay(any(), any(), any());
        verify(savingsDirectory, times(1)).runEndOfDay(any(), any(), any());
    }

    @Test
    void monthEndClassifiesLoansAndProposesTheProvisionPerBranch() {
        loans.add(position(mwanza, "1000000", 0));    // current: 1%
        loans.add(position(mwanza, "400000", 45));    // substandard: 25%
        loans.add(position(arusha, "200000", 120));   // loss: 100%
        ledger.put("1210", new BigDecimal("1600000"));
        when(ledgerBalances.balanceByBranch(tenantId, "1290", tz.com.microfinace.accounting.entities.Book.REGULATORY)).thenReturn(Map.of(mwanza, new BigDecimal("-50000"))); // 50,000 already held

        EodRun run = service.runDay(tenantId, monthEnd, finance.userId());

        assertThat(run.getStatus()).isEqualTo(EodRunStatus.COMPLETED);
        assertThat(snapshots.values()).extracting(ParSnapshot::getParClass)
                .containsExactlyInAnyOrder(ParClass.CURRENT, ParClass.SUBSTANDARD, ParClass.LOSS);
        PostingService.Posting provision = forApproval.get(0);
        assertThat(provision.sourceEventId()).isEqualTo("PROVISION:" + YearMonth.from(monthEnd));
        assertThat(provision.book()).as("without IFRS 9 the provision is the allowance of every book").isEqualTo(tz.com.microfinace.accounting.entities.Book.ALL);
        assertThat(run.getSteps().stream().filter(s -> s.getName() == EodStepName.ECL).findFirst().orElseThrow().getStatus()).isEqualTo(EodStepStatus.SKIPPED);
        // Mwanza needs 10,000 + 100,000 = 110,000 and holds 50,000; Arusha needs 200,000
        assertThat(provision.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("5200");
            assertThat(l.orgUnitId()).isEqualTo(mwanza);
            assertThat(l.debit()).isEqualByComparingTo("60000");
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("1290");
            assertThat(l.orgUnitId()).isEqualTo(arusha);
            assertThat(l.credit()).isEqualByComparingTo("200000");
        });

        ParReport par = service.par(monthEnd, null, finance);
        assertThat(par.getGrossPortfolio()).isEqualByComparingTo("1600000");
        assertThat(par.getPar30()).isEqualByComparingTo("37.50");
        assertThat(par.getPar90()).isEqualByComparingTo("12.50");
        assertThat(par.getProvisionRequired()).isEqualByComparingTo("310000");
    }

    @Test
    void deferredLoanFeesAreReconciledWithTheirLedgerAccount() {
        LoanPortfolio.LoanPosition p = position(mwanza, "1000000", 0);
        loans.add(new LoanPortfolio.LoanPosition(p.loanId(), p.loanNo(), p.branchId(), p.productId(), p.currency(), p.portfolioAccount(),
                p.receivableAccount(), p.principalOutstanding(), p.interestReceivable(), p.dpd(), "2700", new BigDecimal("15000"), null, null));
        ledger.put("1210", new BigDecimal("1000000"));
        ledger.put("2700", new BigDecimal("-15000"));
        assertThat(service.reconcile(tenantId)).isEmpty();

        ledger.put("2700", new BigDecimal("-12000"));
        assertThat(service.reconcile(tenantId)).singleElement().asString()
                .startsWith("deferred loan fees 2700 (TZS): subledger 15000.00, ledger 12000.00");
    }

    @Test
    void withIfrs9TheProvisionStaysInTheRegulatoryBookAndMonthEndPreparesTheEclRun() {
        loans.add(position(mwanza, "1000000", 0));
        ledger.put("1210", new BigDecimal("1000000"));
        when(eclRunner.enabled(tenantId)).thenReturn(true);
        when(eclRunner.monthEnd(eq(tenantId), eq(monthEnd), any())).thenReturn("ECL run ECL-1: 1 loan(s), ECL 3000.00 TZS waits for approval");

        EodRun run = service.runDay(tenantId, monthEnd, finance.userId());

        assertThat(forApproval.get(0).book()).isEqualTo(tz.com.microfinace.accounting.entities.Book.REGULATORY);
        assertThat(run.getSteps().stream().filter(s -> s.getName() == EodStepName.ECL).findFirst().orElseThrow().getMessage()).startsWith("ECL run ECL-1");
        service.runDay(tenantId, monthEnd.plusDays(1), finance.userId());
        verify(eclRunner, times(1)).monthEnd(any(), any(), any()); // month ends only
    }

    @Test
    void aRunRetriedAfterAnUpgradeGetsTheNewStepsInTheirPlace() {
        LocalDate day = monthEnd.minusDays(3);
        EodRun old = new EodRun();
        old.setId(UUID.randomUUID());
        old.setTenantId(tenantId);
        old.setBusinessDate(day);
        old.setStatus(EodRunStatus.FAILED);
        for (EodStepName n : EodStepName.values()) {
            if (n != EodStepName.DELINQUENCY && n != EodStepName.ECL) old.getSteps().add(new EodStep(n, EodStepStatus.PENDING, null, null));
        }
        runs.put(old.getId(), old);
        ledger.put("1210", BigDecimal.ZERO);

        EodRun run = service.runDay(tenantId, day, null);

        assertThat(run.getSteps()).extracting(EodStep::getName).containsExactly(EodStepName.values());
        assertThat(run.getStatus()).isEqualTo(EodRunStatus.COMPLETED);
    }

    @Test
    void provisioningIsSkippedOnOrdinaryDaysAndDaysCloseOnlyAfterTheyEnd() {
        LocalDate day = monthEnd.minusDays(3);
        EodRun run = service.runDay(tenantId, day, null);

        assertThat(run.getSteps().stream().filter(s -> s.getName() == EodStepName.PROVISIONING).findFirst().orElseThrow().getStatus())
                .isEqualTo(EodStepStatus.SKIPPED);
        verify(postingService, never()).submitForApproval(any());
        days.values().iterator().next().setLastClosedDate(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> service.runDay(tenantId, LocalDate.now(), null)).hasMessageContaining("has not ended yet");
    }

    private LoanPortfolio.LoanPosition position(UUID branch, String principal, int dpd) {
        return new LoanPortfolio.LoanPosition(UUID.randomUUID(), "LN-" + dpd, branch, UUID.randomUUID(), "TZS", "1210", "1220",
                new BigDecimal(principal), BigDecimal.ZERO, dpd);
    }

    private static <T extends BaseEntity<UUID>> void store(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            map.put(e.getId(), e);
            return e;
        });
    }
}
