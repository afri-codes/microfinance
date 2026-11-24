package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** CONTROL_FAILED: the owner fixes the control within its SLA; closes itself when passing evidence follows (BP-77 step 3). */
@Entity
@Table(name = "ops_control_tasks", indexes = @Index(name = "ix_ops_control_tasks", columnList = "control_id, closed_at"))
@Getter
@Setter
@NoArgsConstructor
public class ControlTask extends BaseEntity<UUID> {
    @Column(name = "control_id", nullable = false)
    private UUID controlId;
    @Column(name = "evidence_id", nullable = false)
    private UUID evidenceId;
    private UUID owner;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(nullable = false, length = 1000)
    private String problem;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "closed_by_evidence")
    private UUID closedByEvidence;
}
