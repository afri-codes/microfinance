package tz.com.microfinace.eod.dto;

import tz.com.microfinace.eod.entities.ParClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Portfolio at risk and required provisions from a day's snapshot (BP-37, KPI dashboard). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ParReport {
    private LocalDate asOf;
    private UUID branchId;
    private int loans;
    private BigDecimal grossPortfolio;
    /** Principal of loans more than 0, 30 and 90 days past due, as a percentage of the portfolio. */
    private BigDecimal par1;
    private BigDecimal par30;
    private BigDecimal par90;
    private BigDecimal provisionRequired;
    private List<ClassRow> classes;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class ClassRow {
        private ParClass parClass;
        private int loans;
        private BigDecimal principal;
        private BigDecimal provisionRate;
        private BigDecimal provision;
    }
}
