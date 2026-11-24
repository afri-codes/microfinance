package tz.com.microfinace.accounting.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Balance sheet or income statement from the ledger (FR-FIN-07). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class FinancialStatement {
    /** BALANCE_SHEET or INCOME_STATEMENT. */
    private String statement;
    private LocalDate from;
    private LocalDate to;
    private UUID orgUnitId;
    private String currency;
    private List<Section> sections;
    /** Headline figures, e.g. totalAssets, totalLiabilitiesAndEquity, netProfit. */
    private Map<String, BigDecimal> totals;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Section {
        private String name;
        private List<Row> rows;
        private BigDecimal total;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Row {
        private String accountCode;
        private String accountName;
        /** In the account's normal direction (assets as positive debits, liabilities as positive credits ...). */
        private BigDecimal amount;
    }
}
