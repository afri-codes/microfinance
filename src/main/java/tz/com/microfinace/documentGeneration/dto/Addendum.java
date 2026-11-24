package tz.com.microfinace.documentGeneration.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** What a restructure addendum states (BP-24 step 6): the old remaining schedule against the new, and why. */
public record Addendum(String language, String lender, String lenderPhone, String lenderEmail, String borrower, String customerNo, String loanNo,
                       LocalDate issuedOn, String type, String reason, String currency, BigDecimal principalOutstanding, BigDecimal overdueInterest,
                       BigDecimal penalties, boolean penaltiesWaived, boolean arrearsCapitalised, BigDecimal newPrincipal, BigDecimal rate, int tenure,
                       List<Row> oldRemaining, List<Row> newSchedule, BigDecimal oldTotal, BigDecimal newTotal, BigDecimal oldInstalment,
                       BigDecimal newInstalment, String reference) {

    public record Row(int number, LocalDate dueDate, BigDecimal principal, BigDecimal interest, BigDecimal fees, BigDecimal penalties, BigDecimal total) {
    }
}
