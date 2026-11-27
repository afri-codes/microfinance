package tz.com.microfinace.accounting.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.entities.FixedAsset;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class FixedAssetsTest {

    @Test
    void straightLineNeverGoesBelowTheResidualValue() {
        FixedAsset a = new FixedAsset();
        a.setCost(new BigDecimal("1300000"));
        a.setResidualValue(new BigDecimal("100000"));
        a.setUsefulLifeMonths(36);
        assertThat(FixedAssets.charge(a)).isEqualByComparingTo("33333.33");
        a.setAccumulatedDepreciation(new BigDecimal("1180000"));
        assertThat(FixedAssets.charge(a)).as("only what is left above the residual").isEqualByComparingTo("20000");
        a.setAccumulatedDepreciation(new BigDecimal("1200000"));
        assertThat(FixedAssets.charge(a)).isZero();
    }
}
