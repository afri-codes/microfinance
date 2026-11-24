package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A resilience test and its result against the tier's targets (BP-75). */
@Entity
@Table(name = "ops_resilience_tests", indexes = @Index(name = "ix_ops_resilience_tests", columnList = "type, performed_at"))
@Getter
@Setter
@NoArgsConstructor
public class ResilienceTest extends BaseEntity<UUID> {
    public enum Type { BACKUP_RESTORE, REGIONAL_FAILOVER, CHAOS_EXPERIMENT, SCENARIO_EXERCISE, PENETRATION_TEST }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PlatformComponent component;
    /** The institution whose backup was restored (BACKUP_RESTORE), if one. */
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "performed_at", nullable = false)
    private LocalDateTime performedAt;
    @Column(name = "measured_rpo_minutes")
    private Integer measuredRpoMinutes;
    @Column(name = "measured_rto_minutes")
    private Integer measuredRtoMinutes;
    @Column(name = "checksums_match")
    private Boolean checksumsMatch;
    @Column(name = "critical_findings")
    private Integer criticalFindings;
    /** From the integrity check run after the test: ledger balanced, audit chain intact, subledgers agree. */
    @Column(name = "integrity_ok")
    private Boolean integrityOk;
    @Column(nullable = false)
    private boolean passed;
    @Column(name = "result_reason", length = 1000)
    private String resultReason;
    @Column(length = 2000)
    private String lessons;
    @Column(name = "report_file_id")
    private UUID reportFileId;
}
