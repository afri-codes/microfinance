package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.entities.EnquiryStatus;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.DebtBurdenSettings;
import tz.com.microfinace.loans.entities.DebtCheck;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DebtBurdenTest {

    @Test
    void debtsWithOtherLendersStopTheApplicationWithReasonsAndTheStopIsRecorded() {
        LoanFixture f = new LoanFixture();
        // the bureau: three other lenders taking 700,000 a month; income 1,500,000
        when(f.bureauService.report(eq(f.tenantId), eq(f.customerId), any(), anyInt(), any())).thenReturn(enquiry(3, "700000", 10));
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        verify(f.bureauService, never()).report(any(), any(), any(), anyInt(), any()); // a draft does not ask the bureau

        assertThatThrownBy(() -> f.applicationService.submit(id, f.officer))
                .hasMessageContaining("debt service would be")
                .hasMessageContaining("% of income (limit 50%)")
                .hasMessageContaining("the customer would have 4 lenders at once (limit 3)");

        DebtCheck stop = f.debtChecks.get(0);
        assertThat(stop.getStage()).isEqualTo("SUBMIT");
        assertThat(stop.isStopped()).isTrue();
        assertThat(stop.getOtherDebtSource()).isEqualTo("BUREAU");
        assertThat(stop.getOtherMonthly()).isEqualByComparingTo("700000");
        assertThat(stop.getDebtServicePercent()).isGreaterThan(new BigDecimal("50"));
        assertThat(stop.getLenders()).isEqualTo(4);
    }

    @Test
    void withoutABureauReportDeclaredDebtsCountAndARequiredReportStopsTheApplication() {
        LoanFixture f = new LoanFixture();
        BureauEnquiry failed = enquiry(0, "0", 0);
        failed.setStatus(EnquiryStatus.FAILED);
        failed.setError("the bureau did not answer: connect timed out");
        when(f.bureauService.report(any(), any(), any(), anyInt(), any())).thenReturn(failed);
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();

        f.applicationService.submit(id, f.officer); // declared debts only, well within the limits
        assertThat(f.applications.get(id).getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        assertThat(f.debtChecks).singleElement().satisfies(c -> {
            assertThat(c.getOtherDebtSource()).isEqualTo("DECLARED");
            assertThat(c.isStopped()).isFalse();
            assertThat(c.getLenders()).isNull();
        });

        DebtBurdenSettings strict = new DebtBurdenSettings();
        strict.setBureauRequired(true);
        when(f.debtSettingsRepository.findByTenantId(f.tenantId)).thenReturn(Optional.of(strict));
        UUID second = f.applicationService.create(f.request("500000", 6), f.officer).getId();
        assertThatThrownBy(() -> f.applicationService.submit(second, f.officer))
                .hasMessageContaining("a credit bureau report is required: the bureau did not answer");
    }

    private static BureauEnquiry enquiry(int otherLenders, String otherMonthly, int worstDpd) {
        BureauEnquiry e = new BureauEnquiry();
        e.setId(UUID.randomUUID());
        e.setStatus(EnquiryStatus.OK);
        e.setOtherLenders(otherLenders);
        e.setOtherMonthly(new BigDecimal(otherMonthly));
        e.setWorstDpd(worstDpd);
        return e;
    }
}
