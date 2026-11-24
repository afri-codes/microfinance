package tz.com.microfinace.product.services;

import tz.com.microfinace.product.entities.FeeType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * The tax rates in force for a product (BP-57, FR-FIN-13), answered by the tax package. A rate given here replaces the
 * product's own fee tax or withholding rate wherever the product is sold or serviced; missing = the product's rate.
 */
public interface ProductTaxes {
    /**
     * @param feeRates        percent per fee type a tax rule covers (0 when exempt)
     * @param withholdingRate percent on savings interest, null = no rule
     */
    record Rates(Map<FeeType, BigDecimal> feeRates, BigDecimal withholdingRate) {
    }

    Rates ratesFor(UUID tenantId, UUID productId, LocalDate on);
}
