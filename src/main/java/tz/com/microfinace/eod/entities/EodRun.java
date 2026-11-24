package tz.com.microfinace.eod.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The end-of-day of one institution for one business date; restarted from the failed step until COMPLETED. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "eod_runs", uniqueConstraints = @UniqueConstraint(name = "uq_eod_runs_date", columnNames = {"tenant_id", "business_date"}))
public class EodRun extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EodRunStatus status;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "finished_at")
    private LocalDateTime finishedAt;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "eod_run_steps", joinColumns = @JoinColumn(name = "run_id"))
    @OrderColumn(name = "position")
    private List<EodStep> steps = new ArrayList<>();
}
