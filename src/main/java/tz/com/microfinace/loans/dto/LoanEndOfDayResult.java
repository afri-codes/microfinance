package tz.com.microfinace.loans.dto;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What a loans end-of-day run did for one institution. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class LoanEndOfDayResult {
    private LocalDate date;
    private int loansProcessed;
    private int interestRecognised;
    private int penaltiesCharged;
    private int overdueLoans;
    private List<String> errors = new ArrayList<>();

    /** Adds the counts of a batch that committed. */
    public void add(LoanEndOfDayResult other) {
        loansProcessed += other.loansProcessed;
        interestRecognised += other.interestRecognised;
        penaltiesCharged += other.penaltiesCharged;
        overdueLoans += other.overdueLoans;
        errors.addAll(other.errors);
    }
}
