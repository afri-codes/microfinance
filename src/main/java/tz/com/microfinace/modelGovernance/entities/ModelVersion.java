package tz.com.microfinace.modelGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A versioned artefact of a model (BP-62 steps 2-8). DEVELOPED, then VALIDATED or VALIDATION_FAILED by an independent
 * validator, APPROVED or REJECTED by the model risk committee, deployed as SHADOW, CHALLENGER or CHAMPION; a replaced
 * champion is SUPERSEDED (still approved: the version a rollback returns to), a breached one ROLLED_BACK.
 */
@Entity
@Table(name = "model_gov_versions", uniqueConstraints = @UniqueConstraint(name = "uq_model_gov_versions", columnNames = {"model_id", "version"}))
@Getter
@Setter
@NoArgsConstructor
public class ModelVersion extends BaseEntity<UUID> {
    public enum Status { DEVELOPED, VALIDATED, VALIDATION_FAILED, APPROVED, REJECTED, SHADOW, CHALLENGER, CHAMPION, SUPERSEDED, ROLLED_BACK, RETIRED }

    public enum Decision { APPROVE, APPROVE_WITH_CONDITIONS, REJECT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "model_id", nullable = false)
    private UUID modelId;
    @Column(nullable = false)
    private int version;
    @Column(name = "artefact_uri", nullable = false, length = 500)
    private String artefactUri;
    /** For a CREDIT_SCORECARD model: the scorecard version it is (0 = the built-in scorecard). */
    @Column(name = "scorecard_version")
    private Integer scorecardVersion;
    @Column(name = "change_summary", nullable = false, length = 1000)
    private String changeSummary;
    @Column(name = "data_lineage", nullable = false, length = 1000)
    private String dataLineage;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DEVELOPED;
    @Column(name = "validation_report_id")
    private UUID validationReportId;
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Decision decision;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(length = 1000)
    private String conditions;
    @Column(name = "committee_minute", length = 200)
    private String committeeMinute;
    @Column(name = "decision_reason", length = 1000)
    private String decisionReason;
    @Column(name = "deployed_at")
    private LocalDateTime deployedAt;
    @Column(name = "deployed_by")
    private UUID deployedBy;
    /** When it first ran in shadow or as challenger. */
    @Column(name = "shadow_since")
    private LocalDateTime shadowSince;
    /** Band shares the population had when validated: what stability is measured against ({"A":0.12,...}). */
    @Column(columnDefinition = "text")
    private String baseline;
    @Column(name = "rolled_back_at")
    private LocalDateTime rolledBackAt;
    @Column(name = "rollback_reason", length = 1000)
    private String rollbackReason;
    @Column(name = "retired_at")
    private LocalDateTime retiredAt;
}
