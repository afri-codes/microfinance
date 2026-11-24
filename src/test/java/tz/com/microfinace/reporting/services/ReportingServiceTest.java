package tz.com.microfinace.reporting.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.accounting.services.LedgerBalances;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.eod.dto.EodSettingsDto;
import tz.com.microfinace.eod.services.EodService;
import tz.com.microfinace.fieldOps.services.OrgUnitService;
import tz.com.microfinace.product.services.ProductService;
import tz.com.microfinace.reporting.dto.Dashboard;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReportingServiceTest {
    private final UUID tenantId = UUID.randomUUID();
    private final UUID mwanza = UUID.randomUUID(), arusha = UUID.randomUUID();
    private final UUID officer = UUID.randomUUID(), product = UUID.randomUUID();
    private final UUID asha = UUID.randomUUID(), baraka = UUID.randomUUID();
    private final AuthContext ctx = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final LocalDate from = LocalDate.of(2026, 11, 1), to = LocalDate.of(2026, 11, 30);

    private final EntityManager em = mock(EntityManager.class);
    private final Map<String, List<?>> results = new LinkedHashMap<>();
    private final LedgerBalances ledgerBalances = mock(LedgerBalances.class);
    private final EodService eodService = mock(EodService.class);
    private ReportingService service;

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setUp() {
        OrgUnitService orgUnits = mock(OrgUnitService.class);
        ProductService products = mock(ProductService.class);
        service = new ReportingService(orgUnits, products, mock(UserService.class), eodService, ledgerBalances, mock(TenantService.class));
        ReflectionTestUtils.setField(service, "em", em);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(inv -> {
            String jpql = inv.getArgument(0);
            TypedQuery q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            List<?> rows = results.entrySet().stream().filter(e -> jpql.contains(e.getKey())).map(Map.Entry::getValue).findFirst().orElse(List.of());
            when(q.getResultList()).thenReturn(rows);
            when(q.getSingleResult()).thenAnswer(x -> rows.isEmpty() ? BigDecimal.ZERO : rows.get(0));
            return q;
        });
        EodSettingsDto settings = new EodSettingsDto();
        settings.setAllowanceAccount("1290");
        when(eodService.getSettings(ctx)).thenReturn(settings);
        when(ledgerBalances.balance(eq(tenantId), eq("1290"), any())).thenReturn(new BigDecimal("-150000"));

        results.put("from Loan l, LoanInstalment i", List.of(
                loan("LN-1", mwanza, asha, 0, "800000"),
                loan("LN-2", mwanza, asha, 45, "100000"),
                loan("LN-3", arusha, baraka, 120, "100000")));
        results.put("from LoanTransaction t", List.of(
                txn("DISBURSEMENT", "500000", "CASH", "0", mwanza),
                txn("REPAYMENT", "60000", "MOBILE_MONEY", "10000", mwanza),
                txn("REPAYMENT", "20000", "CASH", "2000", arusha)));
        results.put("from LoanInstalment i, Loan l", List.of(new BigDecimal("100000")));
        LocalDateTime t0 = LocalDateTime.of(2026, 11, 3, 9, 0);
        results.put("from LoanApplication a", List.<Object[]>of(
                new Object[]{"DISBURSED", t0, t0.plusHours(4)},
                new Object[]{"APPROVED", t0, t0.plusHours(10)},
                new Object[]{"REJECTED", t0, t0.plusHours(30)}));
        results.put("from SavingsAccount a where", List.<Object[]>of(
                new Object[]{"SA-1", mwanza, asha, product, new BigDecimal("300000"), "ACTIVE", "TZS"},
                new Object[]{"SA-2", arusha, baraka, product, new BigDecimal("200000"), "DORMANT", "TZS"}));
        results.put("from SavingsTransaction t", List.<Object[]>of(
                new Object[]{"DEPOSIT", new BigDecimal("120000"), "BANK"},
                new Object[]{"DEPOSIT", new BigDecimal("80000"), "CASH"},
                new Object[]{"WITHDRAWAL", new BigDecimal("50000"), "CASH"}));
    }

    @Test
    void dashboardComputesPortfolioParCollectionsOriginationAndSavings() {
        Dashboard d = service.dashboard(from, to, null, ctx);

        assertThat(d.portfolio().grossPortfolio()).isEqualByComparingTo("1000000");
        assertThat(d.portfolio().activeBorrowers()).isEqualTo(2);
        assertThat(d.portfolio().par1Percent()).isEqualByComparingTo("20.00");
        assertThat(d.portfolio().par30Percent()).isEqualByComparingTo("20.00");
        assertThat(d.portfolio().par90Percent()).isEqualByComparingTo("10.00");
        assertThat(d.disbursements().amount()).isEqualByComparingTo("500000");
        assertThat(d.collections().collected()).isEqualByComparingTo("80000");
        assertThat(d.collections().collectionRatePercent()).isEqualByComparingTo("80.00");
        assertThat(d.origination().approvalRatePercent()).isEqualByComparingTo("66.67");
        assertThat(d.origination().medianHoursToDecision()).isEqualByComparingTo("10.0");
        assertThat(d.savings().activeSavers()).isEqualTo(2);
        assertThat(d.savings().balances()).isEqualByComparingTo("500000");
        assertThat(d.savings().deposits().amount()).isEqualByComparingTo("200000");
        // money in: 80,000 repayments + 200,000 deposits; digital: 60,000 mobile money + 120,000 bank
        assertThat(d.digitalSharePercent()).isEqualByComparingTo("64.29");
        assertThat(d.provisionCoveragePercent()).isEqualByComparingTo("150.00"); // 150,000 allowance ÷ 100,000 PAR 90
        // 12,000 income over 30 days, annualised (×365/30 = 146,000) ÷ 1,000,000
        assertThat(d.portfolioYieldPercent()).isEqualByComparingTo("14.60");
        assertThat(d.byBranch()).first().satisfies(g -> {
            assertThat(g.id()).isEqualTo(mwanza);
            assertThat(g.grossPortfolio()).isEqualByComparingTo("900000");
            assertThat(g.par30Percent()).isEqualByComparingTo("11.11");
            assertThat(g.disbursedAmount()).isEqualByComparingTo("500000");
            assertThat(g.savingsBalances()).isEqualByComparingTo("300000");
        });
        assertThat(d.byOfficer()).hasSize(1);
    }

    @Test
    void emptyBooksGiveZerosAndBadPeriodsOrPlatformUsersAreRefused() {
        results.clear();
        Dashboard d = service.dashboard(from, to, mwanza, ctx);
        assertThat(d.portfolio().par30Percent()).isEqualByComparingTo("0");
        assertThat(d.collections().collectionRatePercent()).isNull();
        assertThat(d.provisionCoveragePercent()).isNull();
        assertThat(d.origination().medianHoursToDecision()).isNull();

        assertThatThrownBy(() -> service.dashboard(to, from, null, ctx)).hasMessageContaining("start date is after");
        assertThatThrownBy(() -> service.dashboard(from, to, null, new AuthContext(UUID.randomUUID(), null, null, "PLATFORM")))
                .hasMessageContaining("per institution");
    }

    @Test
    void exportsAreCsvWithEscapedAndDefusedCells() {
        String csv = new ReportExports(service).export("savings-balances", from, to, null, ctx);
        assertThat(csv.split("\r\n")).hasSize(3).startsWith("account_no,branch_id,customer_id,product_id,status,currency,balance");
        assertThat(ReportExports.cell("Mwanza, Kati")).isEqualTo("\"Mwanza, Kati\"");
        assertThat(ReportExports.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(ReportExports.cell(new BigDecimal("-500.00"))).isEqualTo("-500.00");
        assertThatThrownBy(() -> new ReportExports(service).export("nope", from, to, null, ctx)).hasMessageContaining("available: loan-portfolio");
    }

    private Object[] loan(String no, UUID branch, UUID customer, int dpd, String outstanding) {
        return new Object[]{UUID.randomUUID(), no, branch, officer, product, customer, dpd, new BigDecimal(outstanding), from, new BigDecimal(outstanding)};
    }

    private Object[] txn(String type, String amount, String channel, String interest, UUID branch) {
        return new Object[]{type, new BigDecimal(amount), channel, new BigDecimal(interest), BigDecimal.ZERO, BigDecimal.ZERO, from, "LN-1", branch, officer, product};
    }
}
