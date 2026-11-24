package tz.com.microfinace.savings.dto;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What a savings end-of-day run did for one institution. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class EndOfDayResult {
    private LocalDate date;
    private int accountsAccrued;
    private int interestPostings;
    private int matured;
    private int maintenanceFees;
    private int madeDormant;
    private int holdsExpired;
    private List<String> errors = new ArrayList<>();

    /** Adds the counts of a batch that committed. */
    public void add(EndOfDayResult other) {
        accountsAccrued += other.accountsAccrued;
        interestPostings += other.interestPostings;
        matured += other.matured;
        maintenanceFees += other.maintenanceFees;
        madeDormant += other.madeDormant;
        holdsExpired += other.holdsExpired;
        errors.addAll(other.errors);
    }
}
