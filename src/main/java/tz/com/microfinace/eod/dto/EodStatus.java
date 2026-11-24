package tz.com.microfinace.eod.dto;

import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class EodStatus {
    private LocalDate lastClosedDate;
    /** The date the next run closes; runs are only possible for days that have ended. */
    private LocalDate nextDate;
    /** What would hold back closing the next date right now. */
    private List<String> openItems;
    private EodRunResponse lastRun;
}
