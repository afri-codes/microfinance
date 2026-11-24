package tz.com.microfinace.integration.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.integration.entities.BureauSubmission;
import tz.com.microfinace.integration.repositories.BureauSubmissionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BureauReportingTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID(), running = UUID.randomUUID(), repaid = UUID.randomUUID();
    private final YearMonth month = YearMonth.of(2026, 10);
    private final CreditBureau bureau = mock(CreditBureau.class);

    @SuppressWarnings("unchecked")
    private BureauReporting reporting() {
        CustomerService customers = mock(CustomerService.class);
        when(customers.getForKyc(tenantId, customerId)).thenReturn(new CustomerKycView(customerId, tenantId, "CU-7", null, null, "Asha Juma", "Asha", null, "Juma", null,
                LocalDate.of(1990, 1, 1), IdType.NATIONAL_ID, "19900101-12345-00001-11", "+255754000111", null, null, java.util.Set.of()));
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), eq(Object[].class))).thenAnswer(i -> {
            String jpql = i.getArgument(0);
            TypedQuery<Object[]> q = mock(TypedQuery.class);
            when(q.setParameter(anyString(), any())).thenReturn(q);
            when(q.getResultList()).thenReturn(jpql.contains("from Loan l") ? List.of(
                    new Object[]{running, "LN-RUN", customerId, "TZS", new BigDecimal("1000000"), month.atDay(1).minusMonths(3), month.atDay(1).plusMonths(9), null, "ACTIVE", 12},
                    new Object[]{repaid, "LN-PAID", customerId, "TZS", new BigDecimal("500000"), month.atDay(1).minusMonths(6), month.atDay(20), month.atDay(20), "CLOSED", 0})
                    : List.<Object[]>of(new Object[]{running, new BigDecimal("700000"), new BigDecimal("95000"), new BigDecimal("95000")}));
            return q;
        });
        BureauSubmissionRepository r = mock(BureauSubmissionRepository.class);
        when(r.save(any())).thenAnswer(i -> i.getArgument(0));
        BureauReporting b = new BureauReporting(bureau, r, customers);
        org.springframework.test.util.ReflectionTestUtils.setField(b, "entityManager", em);
        return b;
    }

    @Test
    void runningAndRepaidLoansAreReportedWithTheirArrears() {
        List<CreditBureau.CreditRecord> records = reporting().records(tenantId, month);
        assertThat(records).hasSize(2);
        CreditBureau.CreditRecord run = records.get(0), paid = records.get(1);
        assertThat(run.status()).isEqualTo("OPEN");
        assertThat(run.outstanding()).isEqualByComparingTo("700000");
        assertThat(run.overdue()).isEqualByComparingTo("95000");
        assertThat(run.daysPastDue()).isEqualTo(12);
        assertThat(run.subject().idNumber()).isEqualTo("19900101-12345-00001-11");
        assertThat(paid.status()).isEqualTo("CLOSED");
        assertThat(paid.outstanding()).isZero();
        assertThat(paid.closedOn()).isEqualTo(month.atDay(20));
    }

    @Test
    void theBureausAnswerIsKept() {
        when(bureau.configured()).thenReturn(true);
        when(bureau.submit(eq(tenantId), eq("2026-10"), anyList())).thenReturn(new CreditBureau.Submission("CRB-55", 1, List.of(new CreditBureau.Rejected("LN-PAID", "ID not found"))));
        BureauSubmission s = reporting().submit(tenantId, "2026-10", null);
        assertThat(s.getStatus()).isEqualTo(BureauSubmission.Status.SENT);
        assertThat(s.getRecords()).isEqualTo(2);
        assertThat(s.getRejected()).isEqualTo("LN-PAID: ID not found");
        when(bureau.configured()).thenReturn(false);
        assertThat(reporting().submit(tenantId, "2026-10", null).getStatus()).isEqualTo(BureauSubmission.Status.NOT_CONFIGURED);
    }
}
