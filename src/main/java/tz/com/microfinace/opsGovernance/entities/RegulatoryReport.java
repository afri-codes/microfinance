package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A regulatory incident report for one affected institution (BP-74 step 4): initial, intermediate or final, in its
 * regulator's template with its deadline. Drafted by the platform; the institution's compliance officer submits it.
 */
@Entity
@Table(name = "ops_regulatory_reports", indexes = @Index(name = "ix_ops_regulatory_reports", columnList = "tenant_id, incident_id"))
@Getter
@Setter
@NoArgsConstructor
public class RegulatoryReport extends BaseEntity<UUID> {
    public enum Stage { INITIAL, INTERMEDIATE, FINAL }

    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 30)
    private String template;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Stage stage;
    @Column(nullable = false)
    private LocalDateTime deadline;
    @Column(nullable = false, columnDefinition = "text")
    private String content;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "submitted_by")
    private UUID submittedBy;
    @Column(name = "regulator_reference", length = 100)
    private String regulatorReference;
}
