package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import tz.com.microfinace.audit.entities.NotAudited;

import java.time.LocalDateTime;
import java.util.UUID;

/** The incident timeline: what happened and was done, when, by whom (BP-74; reports are built from it). */
@Entity
@NotAudited
@Table(name = "ops_incident_events", indexes = @Index(name = "ix_ops_incident_events", columnList = "incident_id, at"))
@Getter
@Setter
@NoArgsConstructor
public class IncidentEvent extends BaseEntity<UUID> {
    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;
    @Column(nullable = false)
    private LocalDateTime at;
    /** DETECTED, CLASSIFIED, MAJOR_DECLARED, UPDATE, STATUS, TASK, INTEGRITY_CHECK, REVIEW. */
    @Column(nullable = false, length = 30)
    private String kind;
    @Column(nullable = false, length = 2000)
    private String text;
}
