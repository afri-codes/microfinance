package tz.com.microfinace.accounting.dto;

import tz.com.microfinace.accounting.entities.AccountType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Balances of every posting account as of a date (BP-37 step 4). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrialBalance {
    private LocalDate asOf;
    /** Branch filter; empty = whole institution. */
    private UUID orgUnitId;
    private String currency;
    private List<Row> rows;
    private BigDecimal totalDebit;
    private BigDecimal totalCredit;
    private boolean balanced;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Row {
        private String accountCode;
        private String accountName;
        private AccountType type;
        private BigDecimal debitBalance;
        private BigDecimal creditBalance;
    }
}
