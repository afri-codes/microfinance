package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BNPL at checkout (BP-69) and embedded origination on the lending engine. */
class InstantLoanTest {
    private final LoanFixture f = new LoanFixture();

    InstantLoanTest() {
        f.product.setFees(List.of());
        f.product.setRequiredDocuments(Set.of());
        f.product.getLoanTerms().setGuarantorsRequired(0);
    }

    @Test
    void aPlanAtCheckoutIsOwedToTheMerchantAtOnceAndARefundComesBackTheSameWay() {
        assertThatThrownBy(() -> f.applicationService.instantLoan(request(Channel.BANK), f.officer)).hasMessageContaining("pays a merchant");
        f.product.getLoanTerms().setGuarantorsRequired(1);
        assertThatThrownBy(() -> f.applicationService.instantLoan(request(Channel.MERCHANT), f.officer)).hasMessageContaining("cannot be granted at checkout");
        f.product.getLoanTerms().setGuarantorsRequired(0);

        var plan = f.applicationService.instantLoan(request(Channel.MERCHANT), f.officer);
        Loan loan = f.loans.get(plan.getId());
        LoanApplication a = f.applications.get(loan.getApplicationId());
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.DISBURSED);
        assertThat(loan.getOfficerId()).as("the merchant's relationship officer").isEqualTo(f.officer.userId());
        assertThat(a.getDisbursementReference()).isEqualTo("BNPL-K7Q2M9XA");
        assertThat(f.postings.get(f.postings.size() - 1).lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo(LoanBook.MERCHANT_PAYABLE);
            assertThat(l.credit()).isEqualByComparingTo("300000");
        });

        f.loanService.repay(loan.getId(), new RepaymentRequest(new BigDecimal("100000"), Channel.MERCHANT, "REFUND-1", "Merchant refund"), "BNPL_REFUND:1", f.officer);
        assertThat(f.postings.get(f.postings.size() - 1).lines()).anySatisfy(l -> {
            assertThat(l.accountCode()).isEqualTo(LoanBook.MERCHANT_PAYABLE);
            assertThat(l.debit()).isEqualByComparingTo("100000");
        });
        assertThat(f.balanced()).isTrue();

        loan.setDpd(5); // in arrears: no new plan
        assertThatThrownBy(() -> f.applicationService.instantLoan(request(Channel.MERCHANT), f.officer)).hasMessageContaining("days in arrears");
    }

    @Test
    void aPartnersApplicationIsADraftForStaffOnceForEachReference() {
        ApplicationRequest r = f.request("400000", 6);
        var a = f.applicationService.createForPartner(r, "cl_hesabu", "HB-77", new tz.com.microfinace.auth.services.AuthContext(null, f.tenantId, null, "PARTNER"));
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        assertThat(a.getPartnerClientId()).isEqualTo("cl_hesabu");
        assertThat(a.getOfficerId()).isNull();
        assertThatThrownBy(() -> f.applicationService.createForPartner(r, "cl_hesabu", "HB-77", new tz.com.microfinace.auth.services.AuthContext(null, f.tenantId, null, "PARTNER")))
                .hasMessageContaining("already submitted");
        f.applicationService.update(a.getId(), r, f.officer);
        assertThat(Optional.ofNullable(f.applications.get(a.getId()).getOfficerId())).contains(f.officer.userId());
    }

    private LoanApplicationService.InstantLoanRequest request(Channel channel) {
        return new LoanApplicationService.InstantLoanRequest(f.customerId, f.product.getProductId(), new BigDecimal("300000"), 3, RepaymentFrequency.MONTHLY,
                "Phone at Duka Online", channel, "BNPL-K7Q2M9XA", f.officer.userId());
    }
}
