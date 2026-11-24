package tz.com.microfinace.eod.dto;

import tz.com.microfinace.eod.entities.EodRun;
import tz.com.microfinace.eod.entities.EodRunStatus;
import tz.com.microfinace.eod.entities.EodStep;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class EodRunResponse {
    private UUID id;
    private LocalDate businessDate;
    private EodRunStatus status;
    private int attempts;
    private List<EodStep> steps;
    private UUID startedBy;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

    public static EodRunResponse from(EodRun r) {
        return new EodRunResponse(r.getId(), r.getBusinessDate(), r.getStatus(), r.getAttempts(), List.copyOf(r.getSteps()), r.getCreatedBy(),
                r.getCreatedAt(), r.getFinishedAt());
    }
}
