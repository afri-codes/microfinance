package tz.com.microfinace.migration.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.customer.dto.CustomerDetail;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.dto.OrgUnitResponse;
import tz.com.microfinace.fieldOps.services.OrgUnitService;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.services.LoanImporter;
import tz.com.microfinace.migration.dto.MigrationReport;
import tz.com.microfinace.migration.entities.MigrationBatch;
import tz.com.microfinace.migration.entities.MigrationKind;
import tz.com.microfinace.migration.entities.RowStatus;
import tz.com.microfinace.product.dto.ProductResponse;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.RepaymentFrequency;
import tz.com.microfinace.product.services.ProductService;
import tz.com.microfinace.savings.services.SavingsImporter;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MigrationLoaderTest {
    private final tz.com.microfinace.cash.services.CashDirectory cashDirectory = mock(tz.com.microfinace.cash.services.CashDirectory.class);
    private final UUID tenantId = UUID.randomUUID(), mwz = UUID.randomUUID(), ho = UUID.randomUUID();
    private final UUID akiba = UUID.randomUUID(), biashara = UUID.randomUUID();
    private final AuthContext ctx = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final LocalDate cutOver = LocalDate.of(2026, 10, 31);

    private final CustomerService customerService = mock(CustomerService.class);
    private final KycService kycService = mock(KycService.class);
    private final SavingsImporter savingsImporter = mock(SavingsImporter.class);
    private final LoanImporter loanImporter = mock(LoanImporter.class);
    private final PostingService postingService = mock(PostingService.class);
    private final GlAccountDirectory glAccountDirectory = mock(GlAccountDirectory.class);
    private final List<MigrationLoader.RowData> rows = new ArrayList<>();
    private MigrationLoader loader;
    private MigrationBatch batch;

    @BeforeEach
    void setUp() {
        OrgUnitService orgUnits = mock(OrgUnitService.class);
        ProductService products = mock(ProductService.class);
        TenantService tenants = mock(TenantService.class);
        when(cashDirectory.vaultAccount(any())).thenReturn("1110");
        when(cashDirectory.tillAccount(any())).thenReturn("1120");
        when(cashDirectory.vaultOpeningProblem(any(), any(), any())).thenReturn(java.util.Optional.empty());
        loader = new MigrationLoader(customerService, kycService, savingsImporter, loanImporter, mock(UserService.class), orgUnits, products,
                glAccountDirectory, postingService, tenants, cashDirectory);
        TenantSettingsDto settings = new TenantSettingsDto();
        settings.setBaseCurrency("TZS");
        when(tenants.getSettings(tenantId)).thenReturn(settings);
        when(orgUnits.getUnits(null, null, ctx)).thenReturn(List.of(unit(mwz, "MWZ"), unit(ho, "HO")));
        when(products.getProducts(null, null, ctx)).thenReturn(List.of(product(akiba, "AKIBA"), product(biashara, "BIASHARA")));
        VersionResponse savingsV = new VersionResponse();
        savingsV.setGlMappings(Map.of(GlRole.SAVINGS_CONTROL, "2110", GlRole.INTEREST_PAYABLE, "2200", GlRole.INTEREST_EXPENSE, "5100"));
        VersionResponse loanV = new VersionResponse();
        loanV.setGlMappings(Map.of(GlRole.LOAN_PORTFOLIO, "1210", GlRole.INTEREST_RECEIVABLE, "1220", GlRole.INTEREST_INCOME, "4100"));
        when(products.getVersion(akiba, 1, ctx)).thenReturn(savingsV);
        when(products.getVersion(biashara, 1, ctx)).thenReturn(loanV);
        when(glAccountDirectory.postingProblem(eq(tenantId), any(), isNull())).thenReturn(Optional.empty());
        when(customerService.importCustomer(eq(tenantId), any(), any())).thenAnswer(inv -> {
            CustomerDetail d = new CustomerDetail();
            d.setId(UUID.randomUUID());
            d.setCustomerNo("CU-" + inv.getArgument(1, tz.com.microfinace.customer.dto.CustomerRequest.class).getFirstName());
            return d;
        });
        when(savingsImporter.importAccount(any())).thenAnswer(inv -> {
            SavingsImporter.Import in = inv.getArgument(0);
            return new SavingsImporter.Imported(UUID.randomUUID(), "SA-1", "TZS", List.of(
                    new PostingService.Line("2110", mwz, null, in.balance(), akiba, in.customerId(), null),
                    new PostingService.Line("2200", mwz, null, in.accruedInterest(), akiba, in.customerId(), null)));
        });
        when(loanImporter.importLoan(any())).thenAnswer(inv -> {
            LoanImporter.Import in = inv.getArgument(0);
            BigDecimal outstanding = in.schedule().stream().map(i -> i.principalDue().subtract(i.principalPaid())).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new LoanImporter.Imported(UUID.randomUUID(), "LN-1", "TZS", outstanding, BigDecimal.ZERO, 0, List.of(
                    new PostingService.Line("1210", mwz, outstanding, null, biashara, in.customerId(), null)));
        });
        when(postingService.post(any())).thenAnswer(inv -> {
            JournalResponse j = new JournalResponse();
            j.setId(UUID.randomUUID());
            j.setEntryNo("JV-MIG");
            return j;
        });
        batch = new MigrationBatch();
        batch.setId(UUID.randomUUID());
        batch.setTenantId(tenantId);
        batch.setName("Ziwa legacy");
        batch.setCutOverDate(cutOver);

        customer("M-1", "Asha");
        customer("M-2", "Baraka");
        row(MigrationKind.SAVINGS_ACCOUNT, "SV-1", Map.of("customer_ref", "M-1", "product_code", "akiba", "balance", "300,000.00",
                "accrued_interest", "1500", "opened_on", "2021-03-01"));
        row(MigrationKind.LOAN, "L-1", Map.of("customer_ref", "M-2", "product_code", "BIASHARA", "principal", "200000", "rate", "24", "tenure", "2",
                "frequency", "monthly", "disbursed_on", "2026-08-15"));
        row(MigrationKind.LOAN_SCHEDULE, "L-1", Map.of("number", "1", "due_date", "2026-09-15", "principal_due", "100000", "interest_due", "4000",
                "principal_paid", "100000", "interest_paid", "4000"));
        row(MigrationKind.LOAN_SCHEDULE, "L-1", Map.of("number", "2", "due_date", "2026-11-15", "principal_due", "100000", "interest_due", "2000"));
        // Legacy trial balance: cash 400,000 + portfolio 100,000 = savings 300,000 + interest payable 1,500 + capital 198,500
        gl("1110", "MWZ", "400000", null);
        gl("1210", "MWZ", "100000", null);
        gl("2110", "MWZ", null, "300000");
        gl("2200", "MWZ", null, "1500");
        gl("3100", "MWZ", null, "198500");
    }

    @Test
    void aMatchingLoadPostsOneBalancedJournalAndLeavesClearingAtZero() {
        MigrationLoader.Result r = loader.load(batch, rows, ctx, true);

        assertThat(r.hasInvalidRows()).isFalse();
        assertThat(r.report().clean()).as(String.valueOf(r.report().problems())).isTrue();
        assertThat(r.report().trialBalance().balanced()).isTrue();
        assertThat(r.report().controls()).extracting(MigrationReport.Control::accountCode).containsExactly("1210", "2110", "2200");
        assertThat(r.report().controls()).allSatisfy(c -> assertThat(c.difference()).isZero());
        assertThat(r.report().clearing()).isEmpty();

        ArgumentCaptor<PostingService.Posting> posting = ArgumentCaptor.forClass(PostingService.Posting.class);
        verify(postingService).post(posting.capture());
        PostingService.Posting p = posting.getValue();
        assertThat(p.sourceEventId()).isEqualTo("MIGRATION:" + batch.getId());
        assertThat(p.businessDate()).isEqualTo(cutOver);
        // subledger lines plus the trial balance accounts the subledgers do not own; nothing left for clearing
        assertThat(p.lines()).extracting(PostingService.Line::accountCode).containsExactlyInAnyOrder("2110", "2200", "1210", "1110", "3100");
        assertThat(sum(p, true)).isEqualByComparingTo(sum(p, false));
        verify(glAccountDirectory).ensureDefaultAccount(tenantId, "2440", ctx.userId());
        verify(kycService, times(2)).importApproved(eq(tenantId), any(), any(), any(), eq(false), eq(cutOver.plusYears(1)), any());
        // the vault cash also opens the branch vault, so the cash subledger agrees with 1110 after cut-over
        verify(cashDirectory).recordVaultOpening(eq(tenantId), any(), eq("TZS"), argThat(a -> a.compareTo(new BigDecimal("400000")) == 0),
                eq("MIGRATION:" + batch.getId()), any());
    }

    @Test
    void tillCashAndAVaultlessBranchAreRefused() {
        gl("1120", "MWZ", "50000", null);
        when(cashDirectory.vaultOpeningProblem(any(), any(), any())).thenReturn(java.util.Optional.of("the branch has no active TZS vault"));
        MigrationLoader.Result r = loader.load(batch, rows, ctx, false);
        assertThat(r.hasInvalidRows()).isTrue();
        assertThat(r.outcomes().values()).anySatisfy(o -> assertThat(o.error()).contains("till cash: count it into the branch vault"))
                .anySatisfy(o -> assertThat(o.error()).contains("no active TZS vault"));
        verify(cashDirectory, never()).recordVaultOpening(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aSubledgerThatDisagreesWithTheLegacyLedgerIsReportedAndLandsOnClearing() {
        rows.removeIf(r -> r.kind() == MigrationKind.SAVINGS_ACCOUNT);
        row(MigrationKind.SAVINGS_ACCOUNT, "SV-1", Map.of("customer_ref", "M-1", "product_code", "AKIBA", "balance", "290000",
                "accrued_interest", "1500", "opened_on", "2021-03-01"));

        MigrationLoader.Result r = loader.load(batch, rows, ctx, false);

        assertThat(r.report().clean()).isFalse();
        assertThat(r.report().controls()).filteredOn(c -> c.accountCode().equals("2110")).singleElement()
                .satisfies(c -> assertThat(c.difference()).isEqualByComparingTo("10000"));
        assertThat(r.report().clearing()).singleElement().satisfies(c -> {
            assertThat(c.branchCode()).isEqualTo("MWZ");
            assertThat(c.residual()).isEqualByComparingTo("-10000");
        });
        assertThat(r.report().problems()).anyMatch(p -> p.contains("Account 2110 at MWZ") && p.contains("-290000"));
    }

    @Test
    void rowErrorsAreKeptPerLineAndDependentsSayWhy() {
        rows.removeIf(r -> r.kind() == MigrationKind.CUSTOMER && r.legacyRef().equals("M-2"));
        row(MigrationKind.CUSTOMER, "M-2", Map.of("type", "INDIVIDUAL", "first_name", "Baraka", "branch_code", "MWZ", "kyc_tier", "PLATINUM"));
        row(MigrationKind.CUSTOMER, "M-1", Map.of("type", "INDIVIDUAL", "first_name", "Again", "branch_code", "MWZ", "kyc_tier", "BASIC"));
        row(MigrationKind.LOAN_SCHEDULE, "L-9", Map.of("number", "1", "due_date", "2026-09-15", "principal_due", "1", "interest_due", "0"));
        gl("2440", "MWZ", "1", null);
        when(customerService.idByNumber(eq(tenantId), any())).thenReturn(Optional.empty());

        MigrationLoader.Result r = loader.load(batch, rows, ctx, true);
        outcomes = r.outcomes();

        assertThat(error("M-1", MigrationKind.CUSTOMER)).contains("appears more than once");
        assertThat(error("M-2", MigrationKind.CUSTOMER)).contains("kyc_tier 'PLATINUM' must be one of");
        assertThat(error("SV-1", MigrationKind.SAVINGS_ACCOUNT)).contains("the customer M-1 is not loaded");
        assertThat(error("L-1", MigrationKind.LOAN)).contains("the customer M-2 is not loaded");
        assertThat(errors(MigrationKind.LOAN_SCHEDULE)).anyMatch(e -> e.contains("L-9 is not in the loan file"))
                .anyMatch(e -> e.contains("the loan L-1 is not loaded"));
        assertThat(errors(MigrationKind.GL_BALANCE)).anyMatch(e -> e.contains("migration clearing account"));
        verify(postingService, never()).post(any()); // a cut-over with invalid rows posts nothing
        assertThat(r.report().clean()).isFalse();
    }

    @Test
    void scheduleChecksCatchTheUsualLegacyDataProblems() {
        LoanImporter.Instalment one = new LoanImporter.Instalment(1, LocalDate.of(2026, 9, 15), new BigDecimal("100"), BigDecimal.TEN, null, null,
                new BigDecimal("100"), BigDecimal.TEN, null, null);
        assertThatThrownBy(() -> LoanImporterAccess.check(List.of(one), "100")).hasMessageContaining("fully repaid");
        LoanImporter.Instalment overpaid = new LoanImporter.Instalment(1, LocalDate.of(2026, 9, 15), new BigDecimal("100"), BigDecimal.TEN, null, null,
                new BigDecimal("120"), null, null, null);
        assertThatThrownBy(() -> LoanImporterAccess.check(List.of(overpaid), "100")).hasMessageContaining("more paid than due");
        LoanImporter.Instalment due = new LoanImporter.Instalment(1, LocalDate.of(2026, 9, 15), new BigDecimal("90"), BigDecimal.TEN, null, null, null,
                null, null, null);
        assertThatThrownBy(() -> LoanImporterAccess.check(List.of(due), "100")).hasMessageContaining("adds up to 90, not 100");
        LoanImporter.Instalment early = new LoanImporter.Instalment(1, LocalDate.of(2026, 8, 1), new BigDecimal("100"), BigDecimal.TEN, null, null,
                null, null, null, null);
        assertThatThrownBy(() -> LoanImporterAccess.check(List.of(early), "100")).hasMessageContaining("must fall due after 2026-08-15");
    }

    @Test
    void csvIsParsedAgainstTheTemplate() {
        var lines = MigrationCsv.parse(MigrationKind.GL_BALANCE, "﻿Account_Code,branch_code,debit,credit\r\n1110,MWZ,\"5,000\",\r\n\r\n2110,MWZ,,5000\n");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).lineNo()).isEqualTo(2);
        assertThat(lines.get(0).values()).containsEntry("debit", "5,000").doesNotContainKey("credit");
        assertThatThrownBy(() -> MigrationCsv.parse(MigrationKind.GL_BALANCE, "acount_code,branch_code\n1,2\n")).hasMessageContaining("Unknown column");
        assertThatThrownBy(() -> MigrationCsv.parse(MigrationKind.LOAN, "legacy_ref\nx\n")).hasMessageContaining("Missing required column");
        assertThat(MigrationTemplates.csv(MigrationKind.CUSTOMER)).startsWith("legacy_ref,type,first_name").contains("+255754111222");
        assertThat(MigrationCsv.cell("=cmd()")).isEqualTo("'=cmd()");
    }

    /** Reaches the package-private schedule check with a loan of the given principal disbursed 2026-08-15. */
    private static final class LoanImporterAccess {
        static void check(List<LoanImporter.Instalment> s, String principal) {
            try {
                var m = LoanImporter.class.getDeclaredMethod("checkSchedule", LoanImporter.Import.class);
                m.setAccessible(true);
                m.invoke(null, new LoanImporter.Import(null, null, null, null, null, new BigDecimal(principal), BigDecimal.TEN, s.size(),
                        RepaymentFrequency.MONTHLY, LocalDate.of(2026, 8, 15), LocalDate.of(2026, 10, 31), s, "L", null));
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw (RuntimeException) e.getCause();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private String error(String ref, MigrationKind kind) {
        return rows.stream().filter(r -> r.kind() == kind && ref.equals(r.legacyRef())).map(r -> r.id()).map(id -> outcomes.get(id))
                .filter(Objects::nonNull).map(MigrationLoader.Outcome::error).filter(Objects::nonNull).findFirst().orElse("");
    }

    private List<String> errors(MigrationKind kind) {
        return rows.stream().filter(r -> r.kind() == kind).map(r -> outcomes.get(r.id())).filter(o -> o != null && o.status() == RowStatus.INVALID)
                .map(MigrationLoader.Outcome::error).toList();
    }

    private Map<UUID, MigrationLoader.Outcome> outcomes = Map.of();

    private void customer(String ref, String name) {
        row(MigrationKind.CUSTOMER, ref, Map.of("type", "INDIVIDUAL", "first_name", name, "last_name", "Juma", "branch_code", "MWZ", "kyc_tier", "BASIC"));
    }

    private void gl(String code, String branch, String debit, String credit) {
        Map<String, String> v = new HashMap<>(Map.of("account_code", code, "branch_code", branch));
        if (debit != null) v.put("debit", debit);
        if (credit != null) v.put("credit", credit);
        row(MigrationKind.GL_BALANCE, null, v);
    }

    private void row(MigrationKind kind, String ref, Map<String, String> values) {
        rows.add(new MigrationLoader.RowData(UUID.randomUUID(), kind, rows.size() + 2, ref, values));
    }

    private static BigDecimal sum(PostingService.Posting p, boolean debit) {
        return p.lines().stream().map(l -> debit ? l.debit() : l.credit()).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static OrgUnitResponse unit(UUID id, String code) {
        OrgUnitResponse u = new OrgUnitResponse();
        u.setId(id);
        u.setCode(code);
        u.setName(code);
        return u;
    }

    private static ProductResponse product(UUID id, String code) {
        ProductResponse p = new ProductResponse();
        p.setId(id);
        p.setCode(code);
        p.setCurrentVersionNo(1);
        return p;
    }
}
