package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A recovery checklist step (BP-74 step 5) or a review action with its owner (step 6). */
@Entity
@Table(name = "ops_incident_tasks", indexes = @Index(name = "ix_ops_incident_tasks", columnList = "incident_id"))
@Getter
@Setter
@NoArgsConstructor
public class IncidentTask extends BaseEntity<UUID> {
    public enum Kind { RECOVERY, ACTION }

    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false, length = 500)
    private String title;
    private UUID owner;
    @Column(name = "due_on")
    private LocalDate dueOn;
    @Column(name = "done_at")
    private LocalDateTime doneAt;
    @Column(name = "done_by")
    private UUID doneBy;
    @Column(length = 1000)
    private String outcome;
}
