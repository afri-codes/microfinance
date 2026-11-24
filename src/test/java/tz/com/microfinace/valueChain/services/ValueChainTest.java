package tz.com.microfinace.valueChain.services;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.valueChain.entities.VcAgreement;
import tz.com.microfinace.valueChain.entities.VcDelivery;
import tz.com.microfinace.valueChain.repositories.*;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ValueChainTest {
    @Test
    void aValueChainLoanIsPaidOnlyAgainstItsOwnConfirmedDeliveryForExactlyItsValue() {
        UUID tenantId = UUID.randomUUID(), applicationId = UUID.randomUUID();
        VcDeliveryRepository deliveries = mock(VcDeliveryRepository.class);
        VcAgreementRepository agreements = mock(VcAgreementRepository.class);
        VcAgreement a = new VcAgreement();
        a.setId(UUID.randomUUID());
        a.setAgreementNo("VC-1");
        a.setStatus(VcAgreement.Status.ACTIVE);
        when(agreements.findById(a.getId())).thenReturn(Optional.of(a));
        VcDelivery d = new VcDelivery();
        d.setAgreementId(a.getId());
        d.setApplicationId(applicationId);
        d.setValue(new BigDecimal("350000.00"));
        when(deliveries.findByTenantIdAndDeliveryNoteNo(tenantId, "DN-1")).thenReturn(Optional.of(d));
        ValueChain vc = new ValueChain(agreements, deliveries, mock(VcSupplierPaymentRepository.class), mock(VcRemittanceRepository.class), mock(VcRemittanceLineRepository.class),
                mock(LoanService.class), mock(LoanBook.class), mock(PostingService.class), mock(GlAccountDirectory.class), mock(ReportService.class), mock(PlatformTransactionManager.class));

        assertThatThrownBy(() -> vc.requireDelivery(tenantId, applicationId, "DN-1", new BigDecimal("350000"))).hasMessageContaining("not confirmed");
        d.setStatus(VcDelivery.Status.CONFIRMED);
        assertThatThrownBy(() -> vc.requireDelivery(tenantId, UUID.randomUUID(), "DN-1", new BigDecimal("350000"))).hasMessageContaining("another application");
        assertThatThrownBy(() -> vc.requireDelivery(tenantId, applicationId, "DN-1", new BigDecimal("400000"))).hasMessageContaining("must equal the inputs delivered");
        assertThatThrownBy(() -> vc.requireDelivery(tenantId, applicationId, "DN-9", new BigDecimal("350000"))).hasMessageContaining("No delivery note");
        assertThatCode(() -> vc.requireDelivery(tenantId, applicationId, "DN-1", new BigDecimal("350000"))).doesNotThrowAnyException();
        a.setStatus(VcAgreement.Status.CLOSED);
        assertThatThrownBy(() -> vc.requireDelivery(tenantId, applicationId, "DN-1", new BigDecimal("350000"))).hasMessageContaining("CLOSED");
    }
}
