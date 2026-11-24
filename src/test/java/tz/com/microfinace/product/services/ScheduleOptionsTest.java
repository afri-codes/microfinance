package tz.com.microfinace.product.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.product.entities.InterestMethod;
import tz.com.microfinace.product.entities.LoanTerms;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleOptionsTest {
    private static ScheduleCalculator.Input input(InterestMethod method) {
        return new ScheduleCalculator.Input(new BigDecimal("1200000"), 12, RepaymentFrequency.MONTHLY, method, new BigDecimal("24"), 365, 0, 0,
                LocalDate.of(2026, 1, 31), List.of(), 0);
    }

    @Test
    void aStepUpRaisesTheInstalmentEachStepAndStillRepaysThePrincipal() {
        ScheduleCalculator.Schedule flat = ScheduleCalculator.calculate(input(InterestMethod.DECLINING_EQUAL_INSTALMENT));
        ScheduleCalculator.Schedule stepped = ScheduleCalculator.calculate(input(InterestMethod.DECLINING_EQUAL_INSTALMENT),
                new ScheduleCalculator.Options(UnaryOperator.identity(), new BigDecimal("10"), 4));
        List<ScheduleCalculator.Line> l = stepped.lines();
        assertThat(l.get(0).total()).isLessThan(flat.lines().get(0).total());
        assertThat(l.get(1).total()).isEqualByComparingTo(l.get(0).total());
        // every 4 instalments the payment rises by 10% (to the unit, rounding apart)
        assertThat(l.get(4).total().doubleValue()).isCloseTo(l.get(0).total().doubleValue() * 1.1, org.assertj.core.data.Offset.offset(2.0));
        assertThat(l.get(8).total().doubleValue()).isCloseTo(l.get(0).total().doubleValue() * 1.21, org.assertj.core.data.Offset.offset(2.0));
        assertThat(l.stream().map(ScheduleCalculator.Line::principal).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1200000");
        assertThat(l.get(11).balanceAfter()).isEqualByComparingTo("0");
        assertThat(stepped.totalInterest()).isGreaterThan(flat.totalInterest()); // principal is repaid later
    }

    @Test
    void dueDatesOnWeekendsAndHolidaysMoveToTheNextBusinessDay() {
        LocalDate holiday = LocalDate.of(2026, 4, 30);
        UnaryOperator<LocalDate> businessDays = d -> {
            LocalDate x = d;
            while (x.getDayOfWeek() == DayOfWeek.SATURDAY || x.getDayOfWeek() == DayOfWeek.SUNDAY || x.equals(holiday)) x = x.plusDays(1);
            return x;
        };
        ScheduleCalculator.Schedule plain = ScheduleCalculator.calculate(input(InterestMethod.FLAT));
        ScheduleCalculator.Schedule moved = ScheduleCalculator.calculate(input(InterestMethod.FLAT), new ScheduleCalculator.Options(businessDays, null, 0));
        for (int i = 0; i < 12; i++) {
            LocalDate d = moved.lines().get(i).dueDate();
            assertThat(d).isEqualTo(businessDays.apply(plain.lines().get(i).dueDate()));
            assertThat(d.getDayOfWeek()).isNotIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
        }
        assertThat(moved.lines().get(2).dueDate()).isEqualTo(LocalDate.of(2026, 5, 1)); // 30 April 2026 is a holiday here
        assertThat(moved.totalInterest()).isEqualByComparingTo(plain.totalInterest());
    }

    @Test
    void theProductDecidesWhetherDueDatesMove() {
        LoanTerms t = new LoanTerms();
        UnaryOperator<LocalDate> nextDay = d -> d.plusDays(1);
        assertThat(ProductServiceImpl.options(t, nextDay).dueDates().apply(LocalDate.of(2026, 1, 1))).isEqualTo(LocalDate.of(2026, 1, 1));
        t.setBusinessDayDueDates(true);
        assertThat(ProductServiceImpl.options(t, nextDay).dueDates().apply(LocalDate.of(2026, 1, 1))).isEqualTo(LocalDate.of(2026, 1, 2));
    }
}
