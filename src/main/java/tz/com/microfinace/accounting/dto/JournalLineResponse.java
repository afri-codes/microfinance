package tz.com.microfinace.accounting.dto;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class JournalLineResponse {
    private int lineNo;
    private String accountCode;
    private String accountName;
    private UUID orgUnitId;
    private BigDecimal debit;
    private BigDecimal credit;
    private UUID productId;
    private UUID customerId;
    private String narration;
}
