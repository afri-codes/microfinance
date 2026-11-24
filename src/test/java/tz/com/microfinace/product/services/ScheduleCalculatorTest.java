package tz.com.microfinace.product.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleCalculatorTest {
    private static final LocalDate DISBURSED = LocalDate.of(2026, 1, 15);

    @Test
    void decliningBalanceUsesTheAnnuityAndAprEqualsTheRateWithoutFees() {
        ScheduleCalculator.Schedule s = calc("1000000", 12, InterestMethod.DECLINING_EQUAL_INSTALMENT, "24", 0, 0, List.of());

        // A = P r (1+r)^n / ((1+r)^n - 1) with r = 2% a month
        assertThat(s.lines().get(0).total()).isEqualByComparingTo("94559.60");
        assertThat(s.lines().get(0).interest()).isEqualByComparingTo("20000.00");
        assertThat(s.lines().get(0).dueDate()).isEqualTo(LocalDate.of(2026, 2, 15));
        assertThat(s.lines().get(11).balanceAfter()).isEqualByComparingTo("0");
        assertThat(s.lines().stream().map(ScheduleCalculator.Line::principal).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000000");
        assertThat(s.apr()).isEqualByComparingTo("24.00");
        assertThat(s.effectiveRate()).isEqualByComparingTo("26.82");
    }

    @Test
    void flatInterestIsOnTheOriginalPrincipal() {
        ScheduleCalculator.Schedule s = calc("1200000", 12, InterestMethod.FLAT, "24", 0, 0, List.of());

        assertThat(s.lines()).allSatisfy(l -> {
            assertThat(l.interest()).isEqualByComparingTo("24000");
            assertThat(l.principal()).isEqualByComparingTo("100000");
        });
        assertThat(s.totalInterest()).isEqualByComparingTo("288000");
        assertThat(s.apr()).isGreaterThan(new BigDecimal("40")); // flat 24% costs far more than 24% declining
    }

    @Test
    void equalPrincipalInstalmentsFall() {
        ScheduleCalculator.Schedule s = calc("600000", 6, InterestMethod.DECLINING_EQUAL_PRINCIPAL, "12", 0, 0, List.of());

        assertThat(s.lines()).allSatisfy(l -> assertThat(l.principal()).isEqualByComparingTo("100000"));
        assertThat(s.lines().get(0).interest()).isEqualByComparingTo("6000");
        assertThat(s.lines().get(5).interest()).isEqualByComparingTo("1000");
    }

    @Test
    void balloonPaysInterestOnlyThenThePrincipal() {
        ScheduleCalculator.Schedule s = calc("500000", 4, InterestMethod.BALLOON, "12", 0, 0, List.of());

        assertThat(s.lines().subList(0, 3)).allSatisfy(l -> assertThat(l.principal()).isEqualByComparingTo("0"));
        assertThat(s.lines().get(3).principal()).isEqualByComparingTo("500000");
        assertThat(s.lines()).allSatisfy(l -> assertThat(l.interest()).isEqualByComparingTo("5000"));
    }

    @Test
    void dailyAccrualCountsActualDays() {
        ScheduleCalculator.Schedule s = calc("365000", 2, InterestMethod.DAILY_ACCRUAL, "10", 0, 0, List.of());

        // 15 Jan to 15 Feb is 31 days: 365000 x 10% x 31 / 365
        assertThat(s.lines().get(0).interest()).isEqualByComparingTo("3100.00");
    }

    @Test
    void graceAndMoratoriumDelayPrincipalAndAddInterestToTheFirstInstalment() {
        ScheduleCalculator.Schedule s = calc("1000000", 6, InterestMethod.DECLINING_EQUAL_PRINCIPAL, "36.5", 2, 10, List.of());

        assertThat(s.lines().get(0).principal()).isEqualByComparingTo("0");
        assertThat(s.lines().get(1).principal()).isEqualByComparingTo("0");
        assertThat(s.lines().get(2).principal()).isEqualByComparingTo("250000");
        assertThat(s.lines().get(0).dueDate()).isEqualTo(LocalDate.of(2026, 2, 25));
        // one month on 1,000,000 at 36.5% plus 10 days of moratorium (10,000)
        assertThat(s.lines().get(0).interest()).isEqualByComparingTo(new BigDecimal("30416.67").add(new BigDecimal("10000")));
    }

    @Test
    void feesAreSplitByWhenTheyAreChargedAndRaiseTheApr() {
        List<ProductFee> fees = List.of(
                new ProductFee("PROC", FeeType.PROCESSING, FeeBasis.PERCENT, new BigDecimal("2"), FeeChargeTime.DEDUCTED_AT_DISBURSEMENT, new BigDecimal("18"), false),
                new ProductFee("APP", FeeType.APPLICATION, FeeBasis.FLAT, new BigDecimal("5000"), FeeChargeTime.UPFRONT, null, false),
                new ProductFee("INS", FeeType.INSURANCE, FeeBasis.FLAT, new BigDecimal("12000"), FeeChargeTime.SPREAD_OVER_INSTALMENTS, null, false),
                new ProductFee("ES", FeeType.EARLY_SETTLEMENT, FeeBasis.PERCENT, new BigDecimal("3"), FeeChargeTime.ON_EVENT, null, false));

        ScheduleCalculator.Schedule s = calc("1000000", 12, InterestMethod.DECLINING_EQUAL_INSTALMENT, "24", 0, 0, fees);

        assertThat(s.deductedFees()).isEqualByComparingTo("23600"); // 20,000 + 18% tax
        assertThat(s.upfrontFees()).isEqualByComparingTo("5000");
        assertThat(s.netDisbursed()).isEqualByComparingTo("971400");
        assertThat(s.lines()).allSatisfy(l -> assertThat(l.fees()).isEqualByComparingTo("1000"));
        // 971,400 received, 12 x 95,559.60 paid (94,559.60 instalment + 1,000 insurance)
        assertThat(s.apr()).isEqualByComparingTo("31.80");
    }

    // Golden cases of MF-DEV-08 section 2.2 (to be confirmed by the finance team before they are frozen)

    @Test
    void goldenCaseGc01FlatSixMonths() {
        ScheduleCalculator.Schedule s = calc("1000000", 6, InterestMethod.FLAT, "24", 0, 0, List.of());
        assertThat(s.lines().get(0).total()).isEqualByComparingTo("186666.67");
        assertThat(s.lines().stream().map(ScheduleCalculator.Line::principal).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000000");
        assertThat(s.lines().get(5).balanceAfter()).isEqualByComparingTo("0");
    }

    @Test
    void goldenCaseGc02DecliningEqualInstalmentSixMonths() {
        ScheduleCalculator.Schedule s = calc("1000000", 6, InterestMethod.DECLINING_EQUAL_INSTALMENT, "24", 0, 0, List.of());
        assertThat(s.lines().get(0).total()).isEqualByComparingTo("178525.81");
        assertThat(s.lines().stream().map(ScheduleCalculator.Line::principal).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000000");
        assertThat(s.lines().get(5).balanceAfter()).isEqualByComparingTo("0");
    }

    @Test
    void goldenCaseGc03DecliningEqualPrincipalFourMonths() {
        ScheduleCalculator.Schedule s = calc("500000", 4, InterestMethod.DECLINING_EQUAL_PRINCIPAL, "30", 0, 0, List.of());
        assertThat(s.lines().get(0).total()).isEqualByComparingTo("137500.00");
        assertThat(s.lines().get(3).total()).isEqualByComparingTo("128125.00");
        assertThat(s.lines().get(3).balanceAfter()).isEqualByComparingTo("0");
    }

    private static ScheduleCalculator.Schedule calc(String amount, int n, InterestMethod method, String rate, int grace, int moratorium, List<ProductFee> fees) {
        return ScheduleCalculator.calculate(new ScheduleCalculator.Input(new BigDecimal(amount), n, RepaymentFrequency.MONTHLY, method,
                new BigDecimal(rate), 365, grace, moratorium, DISBURSED, fees, 2));
    }
}
