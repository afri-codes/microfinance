package tz.com.microfinace.loans.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.loans.entities.CloseReason;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClearanceCertificateTest {
    private final LoanFixture f = new LoanFixture();

    @Test
    @SuppressWarnings("unchecked")
    void onlyARepaidLoanGetsACertificate() {
        Loan loan = f.disbursed("1000000", 6);
        TenantService tenants = mock(TenantService.class);
        TenantResponse t = new TenantResponse();
        t.setLegalName("Upendo SACCOS Ltd");
        when(tenants.getTenant(f.tenantId)).thenReturn(t);
        when(f.customerService.getForKyc(eq(f.tenantId), any())).thenReturn(new CustomerKycView(f.customerId, f.tenantId, "CU-1", null, null, "Neema Mushi", null, null, null,
                null, null, null, "19850101-1", null, null, null, java.util.Set.of()));
        EntityManager em = mock(EntityManager.class);
        TypedQuery<BigDecimal> sum = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(BigDecimal.class))).thenReturn(sum);
        when(sum.setParameter(anyString(), any())).thenReturn(sum);
        when(sum.getSingleResult()).thenReturn(new BigDecimal("1080000"));
        TypedQuery<Object[]> liens = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Object[].class))).thenReturn(liens);
        when(liens.setParameter(anyString(), any())).thenReturn(liens);
        when(liens.getResultList()).thenReturn(List.<Object[]>of(new Object[]{"COL-1", "Plot 12", "RELEASED"}));
        ClearanceCertificate c = new ClearanceCertificate(f.loanRepository, f.customerService, tenants);
        org.springframework.test.util.ReflectionTestUtils.setField(c, "entityManager", em);

        assertThatThrownBy(() -> c.pdf(loan.getId(), f.officer)).hasMessageContaining("repaid in full");
        loan.setStatus(LoanStatus.CLOSED);
        loan.setCloseReason(CloseReason.PAID_OFF);
        loan.setClosedOn(LocalDate.now());
        byte[] pdf = c.pdf(loan.getId(), f.officer);
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }
}
