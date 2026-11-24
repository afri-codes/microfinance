package tz.com.microfinace.loans.dto;

import tz.com.microfinace.loans.entities.InstalmentStatus;
import tz.com.microfinace.loans.entities.LoanInstalment;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class InstalmentResponse {
    private int number;
    private LocalDate dueDate;
    private BigDecimal principalDue;
    private BigDecimal interestDue;
    private BigDecimal feeDue;
    private BigDecimal penaltyDue;
    private BigDecimal totalDue;
    private BigDecimal totalPaid;
    private BigDecimal outstanding;
    private InstalmentStatus status;
    private LocalDate paidOn;

    public static InstalmentResponse from(LoanInstalment i) {
        BigDecimal due = i.getPrincipalDue().add(i.getInterestDue()).add(i.getFeeDue()).add(i.getPenaltyDue());
        BigDecimal paid = i.getPrincipalPaid().add(i.getInterestPaid()).add(i.getFeePaid()).add(i.getPenaltyPaid());
        return new InstalmentResponse(i.getNumber(), i.getDueDate(), i.getPrincipalDue(), i.getInterestDue(), i.getFeeDue(), i.getPenaltyDue(),
                due, paid, i.totalOutstanding(), i.getStatus(), i.getPaidOn());
    }
}
