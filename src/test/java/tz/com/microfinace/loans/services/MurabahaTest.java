package tz.com.microfinace.loans.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.loans.dto.DisbursementRequest;
import tz.com.microfinace.loans.dto.RecommendationRequest;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A Murabaha on the lending engine (BP-67): sold at a fixed price, profit earned per instalment, late charges to charity. */
class MurabahaTest {
    private final LoanFixture f = new LoanFixture();
    private final IslamicFinanceGate gate = mock(IslamicFinanceGate.class);

    MurabahaTest() {
        org.springframework.test.util.ReflectionTestUtils.setField(f.applicationService, "islamicGate", gate);
        LoanTerms t = f.product.getLoanTerms();
        t.setInterestMethod(InterestMethod.FLAT);
        t.setMinRate(new BigDecimal("15"));
        t.setDefaultRate(new BigDecimal("15"));
        t.setMaxRate(new BigDecimal("15"));
        f.product.setFees(List.of());
        f.product.setPenalties(List.of(new ProductPenalty(1, PenaltyBasis.FLAT, new BigDecimal("10000"), PenaltyFrequency.ONCE, null, 0)));
        Map<GlRole, String> gl = new EnumMap<>(GlRole.class);
        gl.putAll(Map.of(GlRole.LOAN_PORTFOLIO, "1270", GlRole.INTEREST_RECEIVABLE, "1275", GlRole.DEFERRED_PROFIT, "1276", GlRole.INTEREST_INCOME, "4160",
                GlRole.FEE_INCOME, "4200", GlRole.CHARITY_FUND, "2730", GlRole.INTEREST_SUSPENSE, "2420", GlRole.LOAN_LOSS_PROVISION, "1290",
                GlRole.WRITE_OFF_EXPENSE, "5300"));
        f.product.setGlMappings(gl);
        f.product.setSharia(new ShariaTerms(IslamicContractType.MURABAHA, "SB-2026/14", LocalDate.now(), null));
    }

    @Test
    void theReceivableIsTheFixedSalePriceProfitIsEarnedOnDueDatesAndLateChargesGoToCharity() {
        UUID id = f.applicationService.create(f.request("2000000", 12), f.officer).getId();
        f.applicationService.submit(id, f.officer);
        f.applicationService.recommend(id, new RecommendationRequest(true, "Motorcycle for boda-boda business"), f.analyst);
        f.applicationService.approve(id, null, f.manager);
        f.applicationService.accept(id, f.officer);
        assertThatThrownBy(() -> f.applicationService.requestDisbursement(id, new DisbursementRequest(Channel.BANK, "TRF-1"), f.operations))
                .hasMessageContaining("is not paid out: deliver the asset");
        f.applicationService.requestDisbursement(id, new DisbursementRequest(Channel.ISLAMIC_ASSET, "MC-1"), f.operations);
        verify(gate).requireSaleReady(f.tenantId, id, "MC-1", new BigDecimal("2000000"), new BigDecimal("300000.00"));
        Loan loan = f.loans.get(f.applicationService.authoriseDisbursement(id, f.manager).getId());
        verify(gate).sold(eq(f.tenantId), eq(id), eq(loan.getId()), eq(loan.getLoanNo()), any(), any());

        // sold: the asset leaves the books at cost, and the receivable is the sale price of 2,300,000
        assertThat(balance("1360")).isEqualByComparingTo("-2000000");
        assertThat(balance("1270").add(balance("1275"))).isEqualByComparingTo("2300000");
        assertThat(balance("1276")).isEqualByComparingTo("-300000");
        assertThat(loan.getDeferredProfit()).isEqualByComparingTo("300000");

        // two instalments fall due: their profit is earned (nothing accrues with time), and each draws one late charge
        f.ageLoan(loan, 3); // two instalments fell due before yesterday
        f.endOfDay.run(f.tenantId, LocalDate.now().minusDays(1), null);
        assertThat(f.postings).noneMatch(p -> p.eventType().equals("LOAN_INTEREST_ACCRUED"));
        assertThat(f.postings).filteredOn(p -> p.eventType().equals("ISLAMIC_PROFIT_EARNED")).hasSize(2);
        assertThat(balance("4160")).isEqualByComparingTo("-50000");
        assertThat(balance("1270").add(balance("1275"))).as("still the sale price: nothing paid").isEqualByComparingTo("2300000");
        assertThat(loan.getDeferredProfit()).isEqualByComparingTo("250000");
        List<LoanInstalment> schedule = f.schedule(loan);
        assertThat(schedule.get(0).getPenaltyDue()).isEqualByComparingTo("10000");

        BigDecimal due = schedule.subList(0, 2).stream().map(LoanInstalment::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        f.loanService.repay(loan.getId(), new RepaymentRequest(due, Channel.BANK, "PAY-1", null), null, f.officer);
        assertThat(balance("2730")).as("late charges to the charity fund").isEqualByComparingTo("-20000");
        assertThat(balance("4300")).isZero();
        assertThat(balance("1270").add(balance("1275"))).isEqualByComparingTo(new BigDecimal("2300000").subtract(due).add(new BigDecimal("20000")));

        // early settlement: the profit not yet earned is given up (a rebate), and the receivable and deferred profit clear
        var quote = f.loanService.payoffQuote(loan.getId(), f.officer);
        f.loanService.settle(loan.getId(), new RepaymentRequest(quote.getTotal(), Channel.BANK, "S-1", null), null, f.officer);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        when(f.loanRepository.findClosedWithDeferredProfit(f.tenantId)).thenAnswer(inv -> f.loans.values().stream()
                .filter(l -> l.getStatus() != LoanStatus.ACTIVE && l.getDeferredProfit().signum() != 0).toList());
        f.endOfDay.run(f.tenantId, LocalDate.now(), null);
        assertThat(loan.getDeferredProfit()).isZero();
        assertThat(balance("1276")).isZero();
        assertThat(balance("1270").add(balance("1275"))).isZero();
        assertThat(f.balanced()).isTrue();
    }

    @Test
    void aConventionalProductKeepsPenaltyIncomeAndAnIslamicOneUsesTheCharityFund() {
        assertThat(f.book.penaltyAccount(f.product)).isEqualTo("2730");
        f.product.setSharia(null);
        f.product.getGlMappings().put(GlRole.PENALTY_INCOME, "4300");
        assertThat(f.book.penaltyAccount(f.product)).isEqualTo("4300");
        assertThat(LoanBook.islamic(null)).isNull();
    }

    private BigDecimal balance(String code) {
        return f.postings.stream().flatMap(p -> p.lines().stream()).filter(l -> l.accountCode().equals(code))
                .map(l -> Optional.ofNullable(l.debit()).orElse(BigDecimal.ZERO).subtract(Optional.ofNullable(l.credit()).orElse(BigDecimal.ZERO)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
