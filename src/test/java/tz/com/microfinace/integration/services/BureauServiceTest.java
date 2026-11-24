package tz.com.microfinace.integration.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.entities.EnquiryStatus;
import tz.com.microfinace.integration.repositories.BureauEnquiryRepository;
import tz.com.microfinace.privacy.services.ConsentLedger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BureauServiceTest {
    private final UUID tenantId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final CreditBureau bureau = mock(CreditBureau.class);
    private final BureauEnquiryRepository repository = mock(BureauEnquiryRepository.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private final ConsentLedger consent = mock(ConsentLedger.class);
    private final tz.com.microfinace.fxReference.services.FxRates fxRates = mock(tz.com.microfinace.fxReference.services.FxRates.class);
    private final tz.com.microfinace.tenant.services.TenantService tenantService = mock(tz.com.microfinace.tenant.services.TenantService.class);
    private final BureauService service = new BureauService(bureau, repository, customerService, consent, fxRates, tenantService);

    @Test
    void onlyWithConsentAndOurOwnAccountsAreLeftOut() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        tz.com.microfinace.tenant.dto.TenantSettingsDto ts = new tz.com.microfinace.tenant.dto.TenantSettingsDto();
        ts.setBaseCurrency("TZS");
        when(tenantService.getSettings(tenantId)).thenReturn(ts);
        when(fxRates.mid(any(), eq("USD"), eq("TZS"))).thenReturn(new BigDecimal("2500"));
        when(repository.findFirstByTenantIdAndCustomerIdAndStatusOrderByCreatedAtDesc(tenantId, customerId, EnquiryStatus.OK)).thenReturn(Optional.empty());
        when(bureau.configured()).thenReturn(true);
        when(bureau.provider()).thenReturn("CREDITINFO_TZ");

        assertThat(service.report(tenantId, customerId, null, 30, null).getStatus()).isEqualTo(EnquiryStatus.NO_CONSENT);
        verify(bureau, never()).enquire(any(), any());

        when(consent.allows(tenantId, customerId, "CREDIT_BUREAU")).thenReturn(true);
        when(customerService.getForKyc(tenantId, customerId)).thenReturn(new CustomerKycView(customerId, tenantId, "CU-1", null, null, "Asha Juma", "Asha", null,
                "Juma", null, LocalDate.of(1990, 1, 1), null, "19900101-11111-00001-1", "+255712000001", null, null, Set.of()));
        when(bureau.memberCode(tenantId)).thenReturn("ZIWA01");
        when(bureau.enquire(eq(tenantId), any())).thenReturn(new CreditBureau.Report("CREDITINFO_TZ", "CI-77", List.of(
                new CreditBureau.Account("Ziwa SACCOS", "ZIWA01", "LOAN", "OPEN", "TZS", new BigDecimal("800000"), new BigDecimal("90000"), 0),
                new CreditBureau.Account("Bank A", "BANKA", "LOAN", "OPEN", "TZS", new BigDecimal("2000000"), new BigDecimal("150000"), 12),
                new CreditBureau.Account("MFI B", "MFIB", "LOAN", "OPEN", "TZS", new BigDecimal("300000"), new BigDecimal("40000"), 0),
                new CreditBureau.Account("MFI B", "MFIB", "OVERDRAFT", "OPEN", "USD", new BigDecimal("20"), new BigDecimal("4"), 0),
                new CreditBureau.Account("Old lender", "OLD", "LOAN", "CLOSED", "TZS", BigDecimal.ZERO, BigDecimal.ZERO, 95))));

        BureauEnquiry ok = service.report(tenantId, customerId, null, 30, null);
        assertThat(ok.getStatus()).isEqualTo(EnquiryStatus.OK);
        assertThat(ok.getReference()).isEqualTo("CI-77");
        assertThat(ok.getOtherLenders()).as("Bank A and MFI B; our own account and the closed one are left out").isEqualTo(2);
        assertThat(ok.getOtherMonthly()).as("150,000 + 40,000 + USD 4 at 2,500").isEqualByComparingTo("200000");
        assertThat(ok.getWorstDpd()).as("open accounts with others only").isEqualTo(12);

        ok.setCreatedAt(LocalDateTime.now().minusDays(3));
        when(repository.findFirstByTenantIdAndCustomerIdAndStatusOrderByCreatedAtDesc(tenantId, customerId, EnquiryStatus.OK)).thenReturn(Optional.of(ok));
        assertThat(service.report(tenantId, customerId, null, 30, null)).as("reused").isSameAs(ok);
        verify(bureau, times(1)).enquire(any(), any());

        when(consent.allows(tenantId, customerId, "CREDIT_BUREAU")).thenReturn(false); // consent withdrawn: the stored report is not used either
        assertThat(service.report(tenantId, customerId, null, 30, null).getStatus()).isEqualTo(EnquiryStatus.NO_CONSENT);
        assertThat(service.recent(tenantId, customerId, 30)).isEmpty();
    }

    private static <T> T eq(T v) {
        return org.mockito.ArgumentMatchers.eq(v);
    }
}
