package tz.com.microfinace.accounting.dto;

import tz.com.microfinace.accounting.entities.FiscalPeriod;
import tz.com.microfinace.accounting.entities.PeriodStatus;

import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class FiscalPeriodResponse {
    private String period;
    private PeriodStatus status;
    private UUID closedBy;
    private LocalDateTime closedAt;
    private UUID reopenedBy;
    private LocalDateTime reopenedAt;
    private String reopenReason;
    private UUID yearEndEntryId;

    public static FiscalPeriodResponse from(FiscalPeriod p) {
        return new FiscalPeriodResponse(p.getPeriod(), p.getStatus(), p.getClosedBy(), p.getClosedAt(), p.getReopenedBy(), p.getReopenedAt(),
                p.getReopenReason(), p.getYearEndEntryId());
    }
}
