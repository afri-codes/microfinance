package tz.com.microfinace.accounting.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Movements of one account between two dates. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccountStatement {
    private String accountCode;
    private String accountName;
    private UUID orgUnitId;
    private LocalDate from;
    private LocalDate to;
    /** Debit minus credit before the first day. */
    private BigDecimal openingBalance;
    private List<Line> lines;
    private BigDecimal closingBalance;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Line {
        private LocalDate businessDate;
        private String entryNo;
        private String description;
        private UUID orgUnitId;
        private BigDecimal debit;
        private BigDecimal credit;
        /** Running debit-minus-credit balance. */
        private BigDecimal balance;
    }
}
