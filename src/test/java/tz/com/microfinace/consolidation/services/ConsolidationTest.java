package tz.com.microfinace.consolidation.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.FiscalPeriod;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.entities.PeriodStatus;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.accounting.services.ReportService.AccountNet;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.consolidation.entities.*;
import tz.com.microfinace.consolidation.repositories.*;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsolidationTest {
    private final UUID parent = UUID.randomUUID(), sub = UUID.randomUUID();
    private final AuthContext accountant = new AuthContext(UUID.randomUUID(), parent, null, "ADMIN"), reviewer = new AuthContext(UUID.randomUUID(), parent, null, "ADMIN"),
            cfo = new AuthContext(UUID.randomUUID(), parent, null, "ADMIN"), subStaff = new AuthContext(UUID.randomUUID(), sub, null, "ADMIN");
    private final Map<UUID, TenantGroup> groups = new LinkedHashMap<>();
    private final Map<UUID, GroupEntity> entities = new LinkedHashMap<>();
    private final Map<UUID, IcAccount> ic = new LinkedHashMap<>();
    private final Map<UUID, GroupClose> closes = new LinkedHashMap<>();
    private final Map<UUID, IcMatch> matches = new LinkedHashMap<>();
    private final Map<UUID, Elimination> eliminations = new LinkedHashMap<>();
    private final Map<UUID, List<AccountNet>> ledgers = new HashMap<>();
    private final ReportService reports = mock(ReportService.class);
    private ConsolidationService service;

    @BeforeEach
    void setUp() {
        TenantGroupRepository gr = store(TenantGroupRepository.class, groups);
        when(gr.existsByCode(any())).thenReturn(false);
        when(gr.findByParentTenantIdOrderByCode(any())).thenAnswer(inv -> groups.values().stream().filter(g -> g.getParentTenantId().equals(inv.getArgument(0))).toList());
        GroupEntityRepository er = store(GroupEntityRepository.class, entities);
        when(er.findByGroupIdOrderByCreatedAt(any())).thenAnswer(inv -> entities.values().stream().filter(e -> e.getGroupId().equals(inv.getArgument(0))).toList());
        when(er.findByGroupIdAndTenantId(any(), any())).thenAnswer(inv -> entities.values().stream()
                .filter(e -> e.getGroupId().equals(inv.getArgument(0)) && e.getTenantId().equals(inv.getArgument(1))).findFirst());
        IcAccountRepository ir = store(IcAccountRepository.class, ic);
        when(ir.findByGroupId(any())).thenAnswer(inv -> ic.values().stream().filter(a -> a.getGroupId().equals(inv.getArgument(0))).toList());
        GroupCloseRepository cr = store(GroupCloseRepository.class, closes);
        when(cr.findByGroupIdAndPeriod(any(), any())).thenAnswer(inv -> closes.values().stream()
                .filter(c -> c.getGroupId().equals(inv.getArgument(0)) && c.getPeriod().equals(inv.getArgument(1))).findFirst());
        IcMatchRepository mr = store(IcMatchRepository.class, matches);
        when(mr.findByCloseIdOrderByCreatedAt(any())).thenAnswer(inv -> matches.values().stream().filter(m -> m.getCloseId().equals(inv.getArgument(0))).toList());
        doAnswer(inv -> matches.values().removeIf(m -> m.getCloseId().equals(inv.getArgument(0)))).when(mr).deleteByCloseId(any());
        when(mr.saveAll(any())).thenAnswer(inv -> {
            ((Iterable<IcMatch>) inv.getArgument(0)).forEach(m -> put(matches, m));
            return inv.getArgument(0);
        });
        EliminationRepository xr = store(EliminationRepository.class, eliminations);
        when(xr.findByCloseIdOrderByCreatedAt(any())).thenAnswer(inv -> eliminations.values().stream().filter(m -> m.getCloseId().equals(inv.getArgument(0))).toList());
        doAnswer(inv -> eliminations.values().removeIf(m -> m.getCloseId().equals(inv.getArgument(0)))).when(xr).deleteByCloseId(any());
        when(xr.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        FiscalPeriodRepository periods = mock(FiscalPeriodRepository.class);
        FiscalPeriod closed = new FiscalPeriod();
        closed.setStatus(PeriodStatus.CLOSED);
        when(periods.findByTenantIdAndPeriod(any(), any())).thenReturn(Optional.of(closed));
        GlAccountRepository accounts = mock(GlAccountRepository.class);
        when(accounts.findByTenantIdAndCodeIgnoreCase(any(), any())).thenAnswer(inv -> {
            GlAccount a = new GlAccount();
            a.setCode(inv.getArgument(1));
            a.setType(type(inv.getArgument(1)));
            return Optional.of(a);
        });
        TenantService tenants = mock(TenantService.class);
        when(tenants.getTenant(parent)).thenReturn(tenant(parent, "ZIWA", "TZ"));
        when(tenants.getTenant(sub)).thenReturn(tenant(sub, "ZIWA-KE", "KE"));
        when(tenants.activeIdByCode("ZIWA-KE")).thenReturn(Optional.of(sub));
        when(tenants.getSettings(any())).thenReturn(new TenantSettingsDto("TZS", null, null, 1, null));
        FxRates fx = mock(FxRates.class);
        when(fx.mid(any(), eq("TZS"), eq("USD"))).thenReturn(new BigDecimal("0.0004"));
        when(fx.mid(any(), eq("KES"), eq("USD"))).thenReturn(new BigDecimal("0.0077"));
        when(reports.baseCurrency(parent)).thenReturn("TZS");
        when(reports.baseCurrency(sub)).thenReturn("KES");
        when(reports.balances(any(), any(), any(), any())).thenAnswer(inv -> {
            List<AccountNet> all = ledgers.get((UUID) inv.getArgument(0));
            return inv.getArgument(1) == null ? all : all.stream().filter(a -> a.type().profitAndLoss()).toList(); // all of it is this year's
        });
        // parent (TZS): bank, investment in KE, due from KE, savings, capital, interest, income from KE, costs
        ledgers.put(parent, List.of(net("1130", 100_000_000), net("1340", 2_500_000), net("1350", 25_000_000), net("2110", -60_000_000),
                net("3100", -50_000_000), net("4100", -20_000_000), net("4700", -250_000), net("5400", 2_750_000)));
        // subsidiary (KES): bank, due to the parent, capital, interest, the parent's charge (booked at a different amount), costs
        ledgers.put(sub, List.of(net("1130", 1_200_000), net("2650", -129_870), net("3100", -1_000_000), net("4100", -300_000),
                net("5700", 13_160), net("5400", 216_710)));
        service = new ConsolidationService(gr, er, ir, cr, mr, xr, reports, periods, accounts, mock(GlAccountDirectory.class), tenants, fx);
    }

    @Test
    void theGroupCloseMatchesEliminatesTranslatesAndNeedsTheCfo() {
        UUID group = service.create(new ConsolidationService.GroupRequest("ZIWA-GROUP", "Ziwa Group", "USD", BigDecimal.ONE), accountant).group().getId();
        assertThatThrownBy(() -> service.invite(group, new ConsolidationService.InviteRequest("ZIWA-KE", BigDecimal.valueOf(40)), accountant))
                .hasMessageContaining("more than 50%");
        GroupEntity invited = service.invite(group, new ConsolidationService.InviteRequest("ZIWA-KE", BigDecimal.valueOf(80)), accountant);
        assertThatThrownBy(() -> service.get(group, subStaff)).as("only the parent's staff run the group").hasMessageContaining("Group not found");
        GroupEntity e = service.respond(invited.getId(), true, subStaff);
        assertThat(e.getEquityRate()).isEqualByComparingTo("0.0077");
        service.setEquityRate(group, e.getId(), new ConsolidationService.EquityRateRequest(new BigDecimal("0.0080"), "Rate on the acquisition date"), accountant);
        map(group, parent, "1340", sub, IcAccount.Kind.RECEIVABLE);
        map(group, sub, "2650", parent, IcAccount.Kind.PAYABLE);
        map(group, parent, "4700", sub, IcAccount.Kind.INCOME);
        map(group, sub, "5700", parent, IcAccount.Kind.EXPENSE);
        map(group, parent, "1350", sub, IcAccount.Kind.INVESTMENT);
        map(group, sub, "3100", parent, IcAccount.Kind.EQUITY);
        assertThatThrownBy(() -> map(group, sub, "1130", parent, IcAccount.Kind.INVESTMENT)).hasMessageContaining("held by the parent");

        String period = YearMonth.now().minusMonths(1).toString();
        ConsolidationService.CloseView v = service.prepare(group, period, accountant);
        Map<String, Object> books = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) v.entities()).get(sub.toString())).get("books");
        assertThat(books).containsKeys("IFRS", "LOCAL_GAAP", "REGULATORY");
        UUID close = v.close().getId();
        v = service.match(close, accountant);
        assertThat(v.matches()).filteredOn(m -> m.getType() == IcMatch.Type.BALANCE).singleElement().satisfies(m -> {
            assertThat(m.getStatus()).isEqualTo(IcMatch.Status.MATCHED); // 2,500,000 TZS and 129,870 KES are both 1,000 USD
            assertThat(m.getAmountA()).isEqualByComparingTo("1000.00");
        });
        IcMatch charge = v.matches().stream().filter(m -> m.getType() == IcMatch.Type.INCOME_EXPENSE).findFirst().orElseThrow();
        assertThat(charge.getStatus()).isEqualTo(IcMatch.Status.MISMATCH);
        assertThat(charge.getDifference()).isEqualByComparingTo("-1.33"); // 100.00 income against 101.33 charge
        assertThatThrownBy(() -> service.proposeEliminations(close, accountant)).hasMessageContaining("mismatch");
        service.resolve(close, charge.getId(), new ConsolidationService.Resolution(true, "KE booked the October invoice at the spot rate; immaterial"), accountant);
        v = service.proposeEliminations(close, accountant);
        assertThat(v.eliminations()).hasSize(3);
        assertThatThrownBy(() -> service.approveEliminations(close, accountant)).hasMessage("You cannot approve a change you made");
        service.approveEliminations(close, reviewer);

        v = service.consolidate(close, reviewer);
        Map<String, Object> s = (Map<String, Object>) v.statements();
        Map<String, Object> bs = (Map<String, Object>) s.get("balanceSheet"), is = (Map<String, Object>) s.get("incomeStatement");
        assertThat((BigDecimal) bs.get("difference")).as("the consolidated balance sheet balances").isEqualByComparingTo("0");
        Function<String, BigDecimal> row = code -> ((List<Map<String, Object>>) bs.get(code.startsWith("G-GOOD") || code.startsWith("1") ? "assets" : "equity"))
                .stream().filter(r -> code.equals(r.get("code"))).map(r -> (BigDecimal) r.get("amount")).findFirst().orElse(BigDecimal.ZERO);
        assertThat(row.apply("1340")).as("eliminated").isEqualByComparingTo("0");
        assertThat(row.apply("1350")).isEqualByComparingTo("0");
        assertThat(row.apply(ConsolidationMath.GOODWILL)).as("10,000 investment less 80% of 8,000 equity").isEqualByComparingTo("3600.00");
        assertThat(row.apply(ConsolidationMath.CTA)).as("KE equity at 0.0080, the rest at 0.0077").isNotEqualByComparingTo("0");
        assertThat(row.apply(ConsolidationMath.NCI)).isPositive();
        assertThat((BigDecimal) is.get("attributableToNonControllingInterests")).isEqualByComparingTo(
                new BigDecimal("300000").subtract(new BigDecimal("229870")).multiply(new BigDecimal("0.0077")).multiply(new BigDecimal("0.2")).setScale(2, java.math.RoundingMode.HALF_UP));

        assertThatThrownBy(() -> service.approveClose(close, reviewer)).as("not the consolidator").hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> service.approveClose(close, accountant)).as("not the preparer").hasMessage("You cannot approve a change you made");
        List<AccountNet> before = ledgers.get(sub);
        List<AccountNet> changed = new ArrayList<>(before);
        changed.set(0, net("1130", 1_200_001));
        changed.set(5, net("5400", 216_709));
        ledgers.put(sub, changed);
        assertThatThrownBy(() -> service.approveClose(close, cfo)).hasMessageContaining("ZIWA-KE's ledger changed");
        ledgers.put(sub, before);
        assertThat(service.approveClose(close, cfo).close().getStatus()).isEqualTo(GroupClose.Status.CLOSED);
        assertThatThrownBy(() -> service.prepare(group, period, accountant)).hasMessageContaining("CLOSED");
    }

    // ---------------------------------------------------------------- helpers

    private void map(UUID group, UUID tenant, String code, UUID counterparty, IcAccount.Kind kind) {
        service.mapAccount(group, new ConsolidationService.IcAccountRequest(tenant, code, counterparty, kind), accountant);
    }

    private static AccountNet net(String code, long amount) {
        return new AccountNet(code, code, type(code), BigDecimal.valueOf(amount));
    }

    private static AccountType type(String code) {
        return switch (code.charAt(0)) {
            case '1' -> AccountType.ASSET;
            case '2' -> AccountType.LIABILITY;
            case '3' -> AccountType.EQUITY;
            case '4' -> AccountType.INCOME;
            default -> AccountType.EXPENSE;
        };
    }

    private static TenantResponse tenant(UUID id, String code, String country) {
        TenantResponse t = new TenantResponse();
        t.setId(id);
        t.setCode(code);
        t.setLegalName(code + " Ltd");
        t.setCountryCode(country);
        return t;
    }

    @SuppressWarnings("unchecked")
    private static <R extends org.springframework.data.jpa.repository.JpaRepository<T, UUID>, T extends BaseEntity<UUID>> R store(Class<R> type, Map<UUID, T> store) {
        R r = mock(type);
        when(r.save(any())).thenAnswer(inv -> put(store, inv.getArgument(0)));
        when(r.findById(any())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        return r;
    }

    private static <T extends BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now().plusNanos(store.size() * 1000L));
        store.put(e.getId(), e);
        return e;
    }
}
