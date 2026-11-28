package tz.com.microfinace.islamicFinance.services;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MudarabahTest {

    @Test
    void theInstitutionSharesProfitAtTheAgreedRatioAndTakesNothingFromALoss() {
        assertThat(Mudarabah.share(new BigDecimal("1000000"), new BigDecimal("40"))).isEqualByComparingTo("400000");
        assertThat(Mudarabah.share(new BigDecimal("333333.33"), new BigDecimal("35.5"))).isEqualByComparingTo("118333.33");
        assertThat(Mudarabah.share(new BigDecimal("-50000"), new BigDecimal("40"))).isZero();
        assertThat(Mudarabah.share(BigDecimal.ZERO, new BigDecimal("40"))).isZero();
    }
}
