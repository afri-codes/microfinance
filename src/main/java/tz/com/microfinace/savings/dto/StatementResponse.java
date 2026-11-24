package tz.com.microfinace.savings.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StatementResponse {
    private String accountNo;
    private String currency;
    private LocalDate from;
    private LocalDate to;
    private BigDecimal openingBalance;
    private List<TransactionResponse> transactions;
    private BigDecimal closingBalance;
}
