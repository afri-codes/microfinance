package tz.com.microfinace.product.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.product.entities.InterestPostingFrequency;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SavingsProjectorTest {

    @Test
    void creditsInterestOnPostingMonthsLessWithholdingTax() {
        SavingsProjector.Projection p = SavingsProjector.project(new BigDecimal("1200000"), null, 6, new BigDecimal("12"),
                InterestPostingFrequency.QUARTERLY, new BigDecimal("10"), 2);

        assertThat(p.months().get(0).interestAccrued()).isEqualByComparingTo("12000");
        assertThat(p.months().get(0).interestPosted()).isEqualByComparingTo("0");
        assertThat(p.months().get(2).interestPosted()).isEqualByComparingTo("36000");
        assertThat(p.months().get(2).tax()).isEqualByComparingTo("3600");
        assertThat(p.months().get(2).balance()).isEqualByComparingTo("1232400");
        assertThat(p.totalTax()).isEqualByComparingTo(p.totalInterest().multiply(new BigDecimal("0.1")).setScale(2, java.math.RoundingMode.HALF_UP));
    }

    @Test
    void recurringContributionsAndInterestAtMaturity() {
        SavingsProjector.Projection p = SavingsProjector.project(new BigDecimal("100000"), new BigDecimal("50000"), 12, new BigDecimal("6"),
                InterestPostingFrequency.AT_MATURITY, null, 0);

        assertThat(p.totalDeposited()).isEqualByComparingTo("650000");
        assertThat(p.months().subList(0, 11)).allSatisfy(m -> assertThat(m.interestPosted()).isEqualByComparingTo("0"));
        assertThat(p.finalBalance()).isEqualByComparingTo(p.totalDeposited().add(p.totalInterest()));
    }

    @Test
    void yieldIsTheAfterTaxRateOnTheMoneyDeposited() {
        SavingsProjector.Projection p = SavingsProjector.project(new BigDecimal("1000000"), null, 12, new BigDecimal("9"),
                InterestPostingFrequency.AT_MATURITY, new BigDecimal("10"), 2);

        assertThat(p.effectiveYield()).isEqualByComparingTo("8.10");
    }
}
