package tz.com.microfinace.riskScoring.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A version of an institution's scorecard (BP-18 controls, BP-62): characteristics with points per bin, band
 * cut-offs and the automated-decision switches, as JSON. Drafted by one person, approved by another; only the
 * approved version scores applications, and each assessment names the version it used.
 */
@Entity
@Table(name = "scorecards", uniqueConstraints = @UniqueConstraint(name = "uq_scorecards_version", columnNames = {"tenant_id", "version"}))
@Getter
@Setter
@NoArgsConstructor
public class Scorecard extends BaseEntity<UUID> {
    public enum Status { DRAFT, APPROVED, RETIRED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false)
    private int version;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(nullable = false, columnDefinition = "text")
    private String config;
    @Column(name = "change_reason", length = 500)
    private String changeReason;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
