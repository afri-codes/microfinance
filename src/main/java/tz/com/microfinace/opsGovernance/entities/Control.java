package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One control of the library (BP-77, DB ops_gov.controls), mapped to the frameworks it satisfies. Automatic controls
 * name the collector that gathers their evidence; manual ones get evidence from their owner or internal audit.
 */
@Entity
@Table(name = "ops_controls", uniqueConstraints = @UniqueConstraint(name = "uq_ops_controls_code", columnNames = "code"))
@Getter
@Setter
@NoArgsConstructor
public class Control extends BaseEntity<UUID> {
    public enum Status { PASSING, FAILING, NO_EVIDENCE, STALE }

    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(length = 2000)
    private String description;
    /** e.g. "ISO27001:A.8.13; SOC2:A1.2; DORA:Art.12". */
    @Column(nullable = false, length = 500)
    private String frameworks;
    private UUID owner;
    /** Evidence older than this many days makes the control STALE. */
    @Column(name = "frequency_days", nullable = false)
    private int frequencyDays;
    /** The automatic collector, empty for a manual control. */
    @Column(length = 40)
    private String collector;
    /** Days a CONTROL_FAILED task has to be fixed. */
    @Column(name = "fix_sla_days", nullable = false)
    private int fixSlaDays = 30;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NO_EVIDENCE;
    @Column(name = "last_evidence_at")
    private LocalDateTime lastEvidenceAt;
}
