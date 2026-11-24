package tz.com.microfinace.eod.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** One step of a run (job_runs / job_failures). */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class EodStep {
    @Enumerated(EnumType.STRING)
    @Column(name = "step", nullable = false)
    private EodStepName name;
    @Enumerated(EnumType.STRING)
    @Column(name = "step_status", nullable = false)
    private EodStepStatus status;
    @Column(name = "message", length = 4000)
    private String message;
    @Column(name = "finished_at")
    private LocalDateTime finishedAt;
}
