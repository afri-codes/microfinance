package tz.com.microfinace.savings.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What the customer receives if a term deposit is broken today (BP-14 step 3). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class BreakQuote {
    private LocalDate maturityDate;
    private BigDecimal balance;
    /** Interest earned so far that is not paid on an early break. */
    private BigDecimal forfeitedInterest;
    private BigDecimal penalty;
    private BigDecimal payout;
}
