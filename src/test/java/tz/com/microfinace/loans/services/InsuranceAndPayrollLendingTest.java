package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.loans.dto.RecommendationRequest;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** E-45 on the lending engine: insurance premiums owed to the insurer, disputed instalments, payroll deduction caps. */
class InsuranceAndPayrollLendingTest {
    private final LoanFixture f = new LoanFixture();

    @Test
    void anInsurancePremiumTakenAtPayoutIsOwedToTheInsurerNotIncome() {
        f.product.setFees(List.of(new ProductFee("CLIFE", FeeType.INSURANCE, FeeBasis.PERCENT, new BigDecimal("1.5"), FeeChargeTime.DEDUCTED_AT_DISBURSEMENT, null, false),
                new ProductFee("PROC", FeeType.PROCESSING, FeeBasis.PERCENT, new BigDecimal("2"), FeeChargeTime.DEDUCTED_AT_DISBURSEMENT, null, false)));
        f.disbursed("1000000", 12);
        PostingService.Posting payout = f.postings.get(f.postings.size() - 1);
        assertThat(payout.lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo(LoanBook.INSURANCE_PAYABLE);
            assertThat(l.credit()).isEqualByComparingTo("15000");
        }).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo("4200");
            assertThat(l.credit()).isEqualByComparingTo("20000");
        });
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void aDisputedInstalmentDrawsNoPenaltyWhileTheDisputeIsOpen() {
        Loan loan = f.disbursed("1000000", 12);
        f.ageLoan(loan, 3);
        List<LoanInstalment> schedule = f.schedule(loan);
        schedule.get(0).setPenaltyPaused(true);
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        assertThat(schedule.get(0).getPenaltyDue()).isZero();
        assertThat(schedule.get(1).getPenaltyDue()).as("the undisputed one is charged").isPositive();
    }

    @Test
    void aPayrollLoanMustFitTheEmployersDeductionCap() {
        PayrollGate gate = mock(PayrollGate.class);
        org.springframework.test.util.ReflectionTestUtils.setField(f.applicationService, "payrollGate", gate);
        f.product.setCategory(ProductCategory.SALARY);
        when(gate.problems(eq(f.tenantId), eq(f.customerId), any(), any())).thenReturn(List.of("payroll deductions would be 120000 a month, above 33% of the net salary (99000)"));
        UUID id = f.applicationService.create(f.request("1000000", 12), f.officer).getId();
        assertThatThrownBy(() -> f.applicationService.submit(id, f.officer)).hasMessageContaining("above 33% of the net salary");
        verify(gate, atLeastOnce()).problems(eq(f.tenantId), eq(f.customerId), eq(id), argThat(m -> m.signum() > 0));
        when(gate.problems(any(), any(), any(), any())).thenReturn(List.of());
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "Civil servant, payroll deduction"), f.analyst);
    }
}
