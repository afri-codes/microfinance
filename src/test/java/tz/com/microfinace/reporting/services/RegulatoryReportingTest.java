package tz.com.microfinace.reporting.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.localisation.services.BusinessCalendar;
import tz.com.microfinace.reporting.entities.*;
import tz.com.microfinace.reporting.repositories.*;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RegulatoryReportingTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext analyst = ctx(), reviewer = ctx(), ceo = ctx();
    private final Map<UUID, RegulatoryObligation> obligations = new LinkedHashMap<>();
    private final Map<UUID, RegulatoryReturn> returns = new LinkedHashMap<>();
    private final Map<UUID, RegulatoryFile> files = new LinkedHashMap<>();
    private final EntityManager em = mock(EntityManager.class);
    private final ReportService reports = mock(ReportService.class);
    private BigDecimal portfolio = new BigDecimal("1000000");
    private RegulatoryReporting service;

    @BeforeEach
    void setUp() {
        RegulatoryObligationRepository or = mock(RegulatoryObligationRepository.class);
        when(or.save(any())).thenAnswer(inv -> put(obligations, inv.getArgument(0)));
        when(or.existsByTenantIdAndTemplateCode(eq(tenantId), any())).thenAnswer(inv -> obligations.values().stream().anyMatch(o -> o.getTemplateCode().equals(inv.getArgument(1))));
        when(or.findByTenantIdOrderByTemplateCode(tenantId)).thenAnswer(inv -> obligations.values().stream().sorted(Comparator.comparing(RegulatoryObligation::getTemplateCode)).toList());
        RegulatoryReturnRepository rr = mock(RegulatoryReturnRepository.class);
        when(rr.save(any())).thenAnswer(inv -> put(returns, inv.getArgument(0)));
        when(rr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(returns.get(inv.getArgument(0))));
        when(rr.findByTenantIdAndTemplateCodeAndPeriodOrderByVersionDesc(eq(tenantId), any(), any())).thenAnswer(inv -> returns.values().stream()
                .filter(x -> x.getTemplateCode().equals(inv.getArgument(1)) && x.getPeriod().equals(inv.getArgument(2)))
                .sorted(Comparator.comparingInt(RegulatoryReturn::getVersion).reversed()).toList());
        when(rr.findByTenantIdAndPeriod(eq(tenantId), any())).thenAnswer(inv -> returns.values().stream().filter(x -> x.getPeriod().equals(inv.getArgument(1))).toList());
        RegulatoryFileRepository fr = mock(RegulatoryFileRepository.class);
        when(fr.save(any())).thenAnswer(inv -> put(files, inv.getArgument(0)));
        when(fr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(files.get(inv.getArgument(0))));
        TenantService tenants = mock(TenantService.class);
        TenantResponse t = new TenantResponse();
        t.setId(tenantId);
        t.setLegalName("Ziwa SACCOS");
        t.setCountryCode("TZ");
        t.setRegulator("Bank of Tanzania");
        when(tenants.getTenant(tenantId)).thenReturn(t);
        BusinessCalendar calendar = mock(BusinessCalendar.class);
        when(calendar.onOrAfter(eq(tenantId), any())).thenAnswer(inv -> inv.getArgument(1));
        when(reports.balances(eq(tenantId), isNull(), any(), any())).thenAnswer(inv -> List.of(
                new ReportService.AccountNet("1130", "Bank", AccountType.ASSET, new BigDecimal("400000")),
                new ReportService.AccountNet("1210", "Loans", AccountType.ASSET, new BigDecimal("1000000")),
                new ReportService.AccountNet("1290", "Allowance", AccountType.ASSET, new BigDecimal("-20000")),
                new ReportService.AccountNet("2110", "Savings", AccountType.LIABILITY, new BigDecimal("-500000")),
                new ReportService.AccountNet("3100", "Capital", AccountType.EQUITY, new BigDecimal("-880000"))));
        when(em.createQuery(anyString(), any())).thenAnswer(inv -> query(inv.getArgument(0), inv.getArgument(1)));
        service = new RegulatoryReporting(or, rr, fr, mock(InsiderRepository.class), reports, tenants, calendar, mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(service, "entityManager", em);
    }

    @Test
    void periodsAndCalendar() {
        assertThat(RegulatoryReporting.periods(RegulatoryTemplates.Frequency.QUARTERLY, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
                .containsExactly("2026-Q1", "2026-Q2", "2026-Q3", "2026-Q4");
        assertThat(RegulatoryReporting.periodEnd(RegulatoryTemplates.Frequency.QUARTERLY, "2026-Q3")).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThatThrownBy(() -> RegulatoryReporting.normalise(RegulatoryTemplates.Frequency.MONTHLY, "2026-Q3")).hasMessageContaining("2026-10");
        assertThat(service.seed(analyst)).extracting(RegulatoryObligation::getTemplateCode)
                .containsExactly("TZ_MONTHLY_PORTFOLIO", "TZ_QUARTERLY_COMPLIANCE", "TZ_QUARTERLY_PRUDENTIAL");
        obligations.values().forEach(o -> o.setCreatedAt(LocalDateTime.now().minusMonths(2))); // set up two months ago
        assertThat(service.calendar(LocalDate.now().minusMonths(1), LocalDate.now().plusMonths(1), analyst))
                .anySatisfy(i -> assertThat(i.status()).isIn("OVERDUE", "DUE_SOON", "NOT_STARTED"));
    }

    @Test
    void generateClearReviewApproveSubmitAndResubmit() {
        service.seed(analyst);
        String last = YearMonth.now().minusMonths(1).toString();
        // the institution has no licence number, and the live portfolio does not agree with the GL
        portfolio = new BigDecimal("990000");
        RegulatoryReporting.ReturnView v = service.generate(new RegulatoryReporting.GenerateRequest("TZ_MONTHLY_PORTFOLIO", last, null), analyst);
        UUID id = v.regulatoryReturn().getId();
        assertThat(v.regulatoryReturn().getStatus()).isEqualTo(RegulatoryReturn.Status.EXCEPTIONS);
        assertThat(v.validations()).filteredOn(k -> !k.passed()).extracting(RegulatoryReporting.Check::code)
                .containsExactlyInAnyOrder("MANDATORY_FIELDS", "GL_PORTFOLIO", "SNAPSHOT_DATE", "LARGE_EXPOSURE_LIMIT");
        assertThat(((Map<?, ?>) ((Map<?, ?>) v.data().get("PORTFOLIO_QUALITY")).get("metrics")).get("par30Percent")).isEqualTo(new BigDecimal("50.51"));
        assertThatThrownBy(() -> service.review(id, null, reviewer)).hasMessageContaining("Clear the exceptions");
        for (String code : List.of("MANDATORY_FIELDS", "GL_PORTFOLIO", "SNAPSHOT_DATE", "LARGE_EXPOSURE_LIMIT")) {
            service.clear(id, new RegulatoryReporting.Clearance(code, "Explained for the test: " + code), reviewer);
        }
        assertThat(returns.get(id).getStatus()).isEqualTo(RegulatoryReturn.Status.GENERATED);
        assertThatThrownBy(() -> service.review(id, null, analyst)).hasMessage("You cannot approve a change you made");
        service.review(id, "Agrees with the October management accounts", reviewer);
        assertThatThrownBy(() -> service.approve(id, reviewer)).hasMessage("You cannot approve a change you made");
        service.approve(id, ceo);
        RegulatoryReporting.Export xml = service.export(id, RegulatoryReturn.Format.XML, analyst);
        assertThat(new String(xml.content(), StandardCharsets.UTF_8)).contains("<Section code=\"PORTFOLIO_QUALITY\"", "<Item key=\"portfolioOutstanding\">990000</Item>");
        service.submit(id, new RegulatoryReporting.SubmitRequest(RegulatoryReturn.Format.XML, "portal", "BOT-ACK-0042"), analyst);
        RegulatoryReturn r1 = returns.get(id);
        assertThat(r1.getStatus()).isEqualTo(RegulatoryReturn.Status.SUBMITTED);
        assertThat(service.submittedFile(id, analyst).content()).isEqualTo(xml.content());
        assertThat(r1.getFileSha256()).hasSize(64);

        // a correction after submission is a new version; the first is superseded when the second goes
        assertThatThrownBy(() -> service.generate(new RegulatoryReporting.GenerateRequest("TZ_MONTHLY_PORTFOLIO", last, null), analyst)).hasMessageContaining("resubmission");
        portfolio = new BigDecimal("1000000");
        UUID id2 = service.generate(new RegulatoryReporting.GenerateRequest("TZ_MONTHLY_PORTFOLIO", last, "Loan LN-7 was missing"), analyst).regulatoryReturn().getId();
        assertThat(returns.get(id2).getVersion()).isEqualTo(2);
        for (String code : List.of("MANDATORY_FIELDS", "SNAPSHOT_DATE", "LARGE_EXPOSURE_LIMIT")) service.clear(id2, new RegulatoryReporting.Clearance(code, "ok"), reviewer);
        service.review(id2, null, reviewer);
        service.approve(id2, ceo);
        service.submit(id2, new RegulatoryReporting.SubmitRequest(RegulatoryReturn.Format.CSV, "PORTAL", "BOT-ACK-0043"), analyst);
        assertThat(r1.getStatus()).isEqualTo(RegulatoryReturn.Status.SUPERSEDED);

        // the running month cannot be approved: the period is not over
        UUID running = service.generate(new RegulatoryReporting.GenerateRequest("TZ_MONTHLY_PORTFOLIO", YearMonth.now().toString(), null), analyst).regulatoryReturn().getId();
        assertThatThrownBy(() -> service.clear(running, new RegulatoryReporting.Clearance("PERIOD_ENDED", "x"), reviewer)).hasMessageContaining("cannot be explained away");
    }

    /** Live portfolio: two loans, one 45 days late (PAR30 50.51% of 990,000). */
    @SuppressWarnings("unchecked")
    private TypedQuery<Object> query(String jpql, Class<?> type) {
        TypedQuery<Object> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.setMaxResults(anyInt())).thenReturn(q);
        List<Object> rows = new ArrayList<>();
        if (type == Object[].class && jpql.contains("LoanInstalment i") && jpql.contains("group by l.id")) {
            BigDecimal half = portfolio.subtract(new BigDecimal("500000"));
            rows.add(new Object[]{UUID.randomUUID(), "LN-1", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 0, half});
            rows.add(new Object[]{UUID.randomUUID(), "LN-2", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 45, new BigDecimal("500000")});
        }
        when(q.getResultList()).thenReturn(rows);
        when(q.getResultStream()).thenAnswer(inv -> Stream.empty());
        when(q.getSingleResult()).thenReturn(type == Long.class ? (Object) 0L : null);
        return q;
    }

    private static <T extends BaseEntity<UUID>> T put(Map<UUID, T> store, T e) {
        if (e.getId() == null) e.setId(UUID.randomUUID());
        if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now());
        store.put(e.getId(), e);
        return e;
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }
}
