package tz.com.microfinace.loans.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What it takes to close a loan today (BP-26). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PayoffQuote {
    private LocalDate asOf;
    private BigDecimal principal;
    /** Interest due and unpaid, plus interest of the current period up to today. */
    private BigDecimal interest;
    private BigDecimal fees;
    private BigDecimal penalties;
    private BigDecimal settlementFee;
    /** Interest of later periods that is not charged on early settlement. */
    private BigDecimal interestWaived;
    private BigDecimal total;
    /** An approved settlement offer's discount, already taken off the total (BP-28 step 7). */
    private BigDecimal discount = BigDecimal.ZERO;

    public PayoffQuote(LocalDate asOf, BigDecimal principal, BigDecimal interest, BigDecimal fees, BigDecimal penalties, BigDecimal settlementFee,
                       BigDecimal interestWaived, BigDecimal total) {
        this(asOf, principal, interest, fees, penalties, settlementFee, interestWaived, total, BigDecimal.ZERO);
    }
}
