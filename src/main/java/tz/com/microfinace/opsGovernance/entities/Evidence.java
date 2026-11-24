package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** Evidence for a control at a time (DB ops_gov.evidence): automatic, from the owner, or an internal audit test. */
@Entity
@Table(name = "ops_evidence", indexes = @Index(name = "ix_ops_evidence_control", columnList = "control_id, collected_at"))
@Getter
@Setter
@NoArgsConstructor
public class Evidence extends BaseEntity<UUID> {
    public enum Source { AUTOMATIC, MANUAL, INTERNAL_AUDIT }

    @Column(name = "control_id", nullable = false)
    private UUID controlId;
    @Column(name = "collected_at", nullable = false)
    private LocalDateTime collectedAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;
    @Column(nullable = false)
    private boolean passed;
    @Column(nullable = false, length = 1000)
    private String summary;
    /** The figures behind the result (JSON). */
    @Column(columnDefinition = "text")
    private String details;
    @Column(name = "file_id")
    private UUID fileId;
    /** SHA-256 of summary and details, so the evidence can be shown unchanged. */
    @Column(nullable = false, length = 64)
    private String sha256;
}
