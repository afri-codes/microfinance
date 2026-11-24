package tz.com.microfinace.modelGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Work for a model's owner: after a rollback or a drift warning (BP-62 step 7), closed with what was done. */
@Entity
@Table(name = "model_gov_tasks", indexes = @Index(name = "ix_model_gov_tasks", columnList = "tenant_id, closed_at"))
@Getter
@Setter
@NoArgsConstructor
public class ModelTask extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "model_id", nullable = false)
    private UUID modelId;
    @Column(name = "version_id")
    private UUID versionId;
    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(nullable = false, length = 1000)
    private String problem;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(length = 1000)
    private String resolution;
}
