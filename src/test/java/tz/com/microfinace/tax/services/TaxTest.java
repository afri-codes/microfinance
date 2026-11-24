package tz.com.microfinace.tax.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.accounting.services.AccountingEvent;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.product.entities.FeeType;
import tz.com.microfinace.product.services.ProductTaxes;
import tz.com.microfinace.tax.entities.*;
import tz.com.microfinace.tax.repositories.*;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaxTest {
    private final UUID tenantId = UUID.randomUUID(), product = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, TaxRule> rules = new LinkedHashMap<>();
    private final List<TaxLine> taxLines = new ArrayList<>();
    private final Map<UUID, FiscalReceipt> receipts = new LinkedHashMap<>();
    private final TaxSettings settings = new TaxSettings();
    private final EInvoiceGateway gateway = mock(EInvoiceGateway.class);
    private TaxEngine engine;
    private EInvoicing eInvoicing;
    private TaxLineRecorder recorder;
    private final JournalEntryRepository entries = mock(JournalEntryRepository.class);
    private final JournalLineRepository journalLines = mock(JournalLineRepository.class);
    private final GlAccountRepository accounts = mock(GlAccountRepository.class);
    private final TaxLineRepository lineRepo = mock(TaxLineRepository.class);
    private final GlAccount root = account("2300", null), wht = account("2310", root), vat = account("2320", root), fees = account("4200", null);

    @BeforeEach
    void setUp() {
        TaxRuleRepository rr = mock(TaxRuleRepository.class);
        when(rr.save(any())).thenAnswer(inv -> {
            TaxRule r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            rules.put(r.getId(), r);
            return r;
        });
        when(rr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(rules.get(inv.getArgument(0))));
        when(rr.findByTenantIdAndStatus(eq(tenantId), any())).thenAnswer(inv -> rules.values().stream().filter(r -> r.getStatus() == inv.getArgument(1)).toList());
        TenantService tenants = mock(TenantService.class);
        TenantResponse t = new TenantResponse();
        t.setCountryCode("KE");
        when(tenants.getTenant(tenantId)).thenReturn(t);
        engine = new TaxEngine(rr, tenants);

        settings.setTenantId(tenantId);
        TaxSettingsRepository sr = mock(TaxSettingsRepository.class);
        when(sr.findByTenantId(tenantId)).thenReturn(Optional.of(settings));
        when(sr.findForUpdateByTenantId(tenantId)).thenReturn(Optional.of(settings));
        FiscalReceiptRepository fr = mock(FiscalReceiptRepository.class);
        when(fr.save(any())).thenAnswer(inv -> {
            FiscalReceipt r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            receipts.put(r.getId(), r);
            return r;
        });
        when(fr.findById(any())).thenAnswer(inv -> Optional.ofNullable(receipts.get(inv.getArgument(0))));
        when(fr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(receipts.get(inv.getArgument(0))));
        when(fr.due(any(), any())).thenAnswer(inv -> receipts.values().stream().filter(r -> (r.getStatus() == FiscalReceipt.Status.PENDING
                || r.getStatus() == FiscalReceipt.Status.FAILED) && (r.getNextAttemptAt() == null || !r.getNextAttemptAt().isAfter(inv.getArgument(0))))
                .map(FiscalReceipt::getId).toList());
        when(fr.findByTenantIdAndBusinessDateBetweenOrderByBusinessDateDesc(eq(tenantId), any(), any())).thenAnswer(inv -> new ArrayList<>(receipts.values()));
        when(lineRepo.saveAll(any())).thenAnswer(inv -> {
            for (TaxLine l : (Iterable<TaxLine>) inv.getArgument(0)) if (!taxLines.contains(l)) taxLines.add(l);
            return inv.getArgument(0);
        });
        when(lineRepo.findByJournalEntryId(any())).thenAnswer(inv -> taxLines.stream().filter(l -> l.getJournalEntryId().equals(inv.getArgument(0))).toList());
        when(lineRepo.existsByJournalEntryId(any())).thenAnswer(inv -> taxLines.stream().anyMatch(l -> l.getJournalEntryId().equals(inv.getArgument(0))));
        when(lineRepo.findByTenantIdAndPeriodOrderByBusinessDate(eq(tenantId), any())).thenAnswer(inv -> taxLines.stream()
                .filter(l -> l.getPeriod().equals(inv.getArgument(1))).toList());
        when(lineRepo.findByTenantIdAndPeriodAndTaxType(eq(tenantId), any(), any())).thenAnswer(inv -> taxLines.stream()
                .filter(l -> l.getPeriod().equals(inv.getArgument(1)) && l.getTaxType() == inv.getArgument(2)).toList());
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        eInvoicing = new EInvoicing(sr, fr, lineRepo, gateway, tm);
        when(accounts.findByTenantIdOrderByCode(tenantId)).thenReturn(List.of(root, wht, vat, fees));
        recorder = new TaxLineRecorder(entries, journalLines, accounts, lineRepo, engine, eInvoicing);
    }

    @Test
    void theMostSpecificApprovedRuleOfEachTypeAppliesAndReplacesTheProductsRate() {
        assertThat(engine.ratesFor(tenantId, product, LocalDate.now())).as("no rules: the product's own rates").isNull();
        List<TaxRule> starter = engine.starter(maker);
        assertThat(starter).extracting(TaxRule::getTaxType).containsExactly(TaxRule.TaxType.EXCISE, TaxRule.TaxType.WITHHOLDING);
        assertThat(engine.ratesFor(tenantId, product, LocalDate.now())).as("drafts do not apply").isNull();
        assertThatThrownBy(() -> engine.decide(starter.get(0).getId(), new TaxEngine.Decision(true, null), maker)).hasMessage("You cannot approve a change you made");
        starter.forEach(r -> engine.decide(r.getId(), new TaxEngine.Decision(true, "Checked with the tax adviser"), checker));

        ProductTaxes.Rates rates = engine.ratesFor(tenantId, product, LocalDate.now());
        assertThat(rates.feeRates().get(FeeType.PROCESSING)).isEqualByComparingTo("20");
        assertThat(rates.withholdingRate()).isEqualByComparingTo("15");

        // insurance fees of this product are exempt from excise; a VAT rule adds to excise on the others
        TaxRule exempt = engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.EXCISE, TaxRule.Base.FEE, product, FeeType.INSURANCE, null, true, null, null, "Exempt"), maker);
        TaxRule vatRule = engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.VAT, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(16), false, null, null, "VAT Act"), maker);
        engine.decide(exempt.getId(), new TaxEngine.Decision(true, null), checker);
        engine.decide(vatRule.getId(), new TaxEngine.Decision(true, null), checker);
        rates = engine.ratesFor(tenantId, product, LocalDate.now());
        assertThat(rates.feeRates().get(FeeType.INSURANCE)).isEqualByComparingTo("16");
        assertThat(rates.feeRates().get(FeeType.PROCESSING)).isEqualByComparingTo("36");
        assertThat(engine.quote(product, FeeType.PROCESSING, new BigDecimal("1000"), null, maker).totalTax()).isEqualByComparingTo("360");

        // a new excise rate from next month ends the old rule the day before
        LocalDate next = LocalDate.now().plusMonths(1).withDayOfMonth(1);
        TaxRule raise = engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.EXCISE, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(25), false, next, null, "Finance Act"), maker);
        engine.decide(raise.getId(), new TaxEngine.Decision(true, null), checker);
        assertThat(starter.get(0).getEffectiveTo()).isEqualTo(next.minusDays(1));
        assertThat(engine.ratesFor(tenantId, product, next).feeRates().get(FeeType.PROCESSING)).isEqualByComparingTo("41");
        assertThatThrownBy(() -> engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.WITHHOLDING, TaxRule.Base.FEE, null, null, BigDecimal.ONE, false, null, null, "x"), maker))
                .hasMessageContaining("withholding is on savings interest");
    }

    @Test
    void postingsWithTaxGetTaxLinesAndAReceiptTheAuthorityAccepts() {
        approve(engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.VAT, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(16), false, null, null, "VAT"), maker));
        approve(engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.EXCISE, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(20), false, null, null, "Excise"), maker));
        settings.setAuthority(TaxSettings.Authority.KRA_ETIMS);
        settings.setEInvoicing(true);
        settings.setDeviceId("KRAMW001");
        settings.setTaxpayerId("P051234567X");

        // fee 10,000 with 36% indirect tax; and a manual journal on the tax account (no base): not a tax line
        UUID fee = post("LOAN_DISBURSED", line(fees, null, "10000", null), line(vat, null, "3600", "10000"));
        post("MANUAL_JOURNAL", line(vat, null, "500", null));
        assertThat(taxLines).hasSize(2).allSatisfy(l -> assertThat(l.getJournalEntryId()).isEqualTo(fee));
        assertThat(taxLines).filteredOn(l -> l.getTaxType() == TaxRule.TaxType.VAT).singleElement().satisfies(l -> {
            assertThat(l.getTaxAmount()).isEqualByComparingTo("1600");
            assertThat(l.getRate()).isEqualByComparingTo("16");
            assertThat(l.getTaxableAmount()).isEqualByComparingTo("10000");
        });
        FiscalReceipt r = receipts.values().iterator().next();
        assertThat(r.getReceiptNo()).isEqualTo("KRAMW001-00000001");
        assertThat(r.getTaxableAmount()).isEqualByComparingTo("10000");
        assertThat(r.getTaxAmount()).isEqualByComparingTo("3600");

        // the authority is down, then accepts
        when(gateway.submit(eq(tenantId), any(), any())).thenReturn(new EInvoiceGateway.Result(false, false, null, null, null, "HTTP 503"))
                .thenReturn(new EInvoiceGateway.Result(true, false, "KRA-REF-9", "VC123", "https://etims/verify/VC123", null));
        eInvoicing.retryDue();
        assertThat(r.getStatus()).isEqualTo(FiscalReceipt.Status.FAILED);
        assertThat(r.getNextAttemptAt()).isAfter(LocalDateTime.now());
        eInvoicing.retryDue();
        assertThat(r.getAttempts()).as("not due yet: waits for the back-off").isEqualTo(1);
        eInvoicing.resubmit(r.getId(), maker);
        assertThat(r.getStatus()).isEqualTo(FiscalReceipt.Status.ACCEPTED);
        assertThat(r.getAuthorityReference()).isEqualTo("KRA-REF-9");
        verify(gateway, times(2)).submit(eq(tenantId), any(), argThat(p -> ((List<?>) p.get("items")).size() == 2 && !p.containsKey("customer")));

        // withholding on savings interest: its own type, no receipt
        post("SAVINGS_INTEREST_POSTED", line(wht, null, "150", "1000"));
        assertThat(taxLines).filteredOn(l -> l.getTaxType() == TaxRule.TaxType.WITHHOLDING).singleElement()
                .satisfies(l -> assertThat(l.getRate()).isEqualByComparingTo("15"));
        assertThat(receipts).hasSize(1);
    }

    @Test
    void aReturnReconcilesWithTheGlAndIsApprovedByAnotherPersonAfterTheMonthCloses() {
        approve(engine.draft(new TaxEngine.RuleRequest(TaxRule.TaxType.VAT, TaxRule.Base.FEE, null, null, BigDecimal.valueOf(18), false, null, null, "VAT"), maker));
        post("SAVINGS_FEE_CHARGED", line(fees, null, "5000", null), line(vat, null, "900", "5000"));
        String month = YearMonth.now().toString();
        FiscalPeriodRepository periods = mock(FiscalPeriodRepository.class);
        FiscalPeriod p = new FiscalPeriod();
        p.setStatus(PeriodStatus.OPEN);
        when(periods.findByTenantIdAndPeriod(tenantId, month)).thenReturn(Optional.of(p));
        EntityManager em = mock(EntityManager.class);
        TypedQuery<BigDecimal> q = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(BigDecimal.class))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getSingleResult()).thenReturn(new BigDecimal("1400")); // the GL also has a 500 manual journal
        ReportService reports = mock(ReportService.class);
        when(reports.baseCurrency(tenantId)).thenReturn("TZS");
        PostingService postings = mock(PostingService.class);
        tz.com.microfinace.accounting.dto.JournalResponse paid = new tz.com.microfinace.accounting.dto.JournalResponse();
        paid.setId(UUID.randomUUID());
        when(postings.post(any())).thenReturn(paid);
        OrgUnitDirectory units = mock(OrgUnitDirectory.class);
        when(units.headOffice(tenantId)).thenReturn(Optional.of(UUID.randomUUID()));
        TaxReturnRepository returns = mock(TaxReturnRepository.class);
        when(returns.save(any())).thenAnswer(inv -> {
            TaxReturn t = inv.getArgument(0);
            if (t.getId() == null) t.setId(UUID.randomUUID());
            return t;
        });
        FiscalReceiptRepository fr = mock(FiscalReceiptRepository.class);
        TaxReturnService service = new TaxReturnService(returns, lineRepo, fr, periods, reports, postings, units);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", em);

        TaxReturn r = service.prepare(new TaxReturnService.PrepareRequest(month, TaxRule.TaxType.VAT), maker);
        when(returns.findByIdAndTenantId(r.getId(), tenantId)).thenReturn(Optional.of(r));
        assertThat(r.getTaxAmount()).isEqualByComparingTo("900");
        assertThat(r.getTaxableAmount()).isEqualByComparingTo("5000");
        assertThat(r.getDifference()).isEqualByComparingTo("500");
        assertThatThrownBy(() -> service.approve(r.getId(), null, maker)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> service.approve(r.getId(), null, checker)).hasMessageContaining("Close " + month);
        p.setStatus(PeriodStatus.CLOSED);
        assertThatThrownBy(() -> service.approve(r.getId(), null, checker)).hasMessageContaining("explain it");
        service.approve(r.getId(), new TaxReturnService.ApproveRequest("Manual correction JE-7 of last month's VAT, to amend"), checker);
        assertThatThrownBy(() -> service.pay(r.getId(), new TaxReturnService.PayRequest("1130", null), checker)).hasMessageContaining("Pay a filed return");
        service.file(r.getId(), new TaxReturnService.FileRequest("TRA-ACK-2026-11-0042"), checker);
        service.pay(r.getId(), new TaxReturnService.PayRequest("1130", null), checker);
        assertThat(r.getStatus()).isEqualTo(TaxReturn.Status.PAID);
        verify(postings).post(argThat(x -> x.eventType().equals("TAX_RETURN_PAID") && x.lines().size() == 2
                && x.lines().get(0).accountCode().equals("2320") && x.lines().get(0).debit().compareTo(new BigDecimal("900")) == 0));
    }

    // ---------------------------------------------------------------- helpers

    private void approve(TaxRule r) {
        engine.decide(r.getId(), new TaxEngine.Decision(true, null), checker);
    }

    /** credit-side lines; a balancing debit to savings is implied (not needed for tax recording). */
    private UUID post(String event, JournalLine... lines) {
        JournalEntry e = new JournalEntry();
        e.setId(UUID.randomUUID());
        e.setTenantId(tenantId);
        e.setEntryNo("JE-" + e.getId().toString().substring(0, 6));
        e.setBusinessDate(LocalDate.now());
        e.setEventType(event);
        int n = 1;
        for (JournalLine l : lines) {
            l.setEntryId(e.getId());
            l.setLineNo(n++);
        }
        when(entries.findById(e.getId())).thenReturn(Optional.of(e));
        when(journalLines.findByEntryIdOrderByLineNo(e.getId())).thenReturn(List.of(lines));
        recorder.on(new AccountingEvent(AccountingEvent.Type.JOURNAL_POSTED, tenantId, e.getId(), e.getEntryNo(), maker.userId()));
        return e.getId();
    }

    private JournalLine line(GlAccount a, UUID productId, String credit, String taxBase) {
        JournalLine l = new JournalLine();
        l.setGlAccountId(a.getId());
        l.setCredit(new BigDecimal(credit));
        l.setBaseCredit(new BigDecimal(credit));
        l.setCurrency("TZS");
        l.setProductId(productId == null ? product : productId);
        l.setTaxBase(taxBase == null ? null : new BigDecimal(taxBase));
        return l;
    }

    private GlAccount account(String code, GlAccount parent) {
        GlAccount a = new GlAccount();
        a.setId(UUID.randomUUID());
        a.setTenantId(tenantId);
        a.setCode(code);
        a.setName(code);
        a.setType(code.startsWith("4") ? AccountType.INCOME : AccountType.LIABILITY);
        a.setParentId(parent == null ? null : parent.getId());
        return a;
    }
}
