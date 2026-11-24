package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * An ICT incident (BP-74, DB ops_gov.incidents): when it started and was detected, what it touched and the
 * classification criteria, from which severity 1-4 and the MAJOR flag follow.
 */
@Entity
@Table(name = "ops_incidents", uniqueConstraints = @UniqueConstraint(name = "uq_ops_incidents_no", columnNames = "incident_no"))
@Getter
@Setter
@NoArgsConstructor
public class Incident extends BaseEntity<UUID> {
    @Column(name = "incident_no", nullable = false, length = 30)
    private String incidentNo;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(length = 4000)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private IncidentCategory category;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PlatformComponent component;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IncidentStatus status = IncidentStatus.OPEN;
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;
    @Column(name = "detected_at", nullable = false)
    private LocalDateTime detectedAt;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    // classification criteria (BP-74 step 2)
    @ElementCollection
    @CollectionTable(name = "ops_incident_tenants", joinColumns = @JoinColumn(name = "incident_id"))
    @Column(name = "tenant_id")
    private Set<UUID> affectedTenants = new HashSet<>();
    @Column(name = "customers_affected", nullable = false)
    private int customersAffected;
    @Column(name = "data_lost", nullable = false)
    private boolean dataLost;
    @Column(name = "money_at_risk", nullable = false, precision = 19, scale = 2)
    private BigDecimal moneyAtRisk = BigDecimal.ZERO;
    /** LOW, MEDIUM or HIGH. */
    @Column(name = "reputational_impact", nullable = false, length = 10)
    private String reputationalImpact = "LOW";
    @Column(nullable = false)
    private int severity = 4;
    @Column(nullable = false)
    private boolean major;
    @Column(name = "major_declared_at")
    private LocalDateTime majorDeclaredAt;
    @Column(name = "classification_reason", length = 1000)
    private String classificationReason;
    @Column(name = "incident_manager")
    private UUID incidentManager;
    /** Raised by the system (integrity check), not by a person. */
    @Column(nullable = false)
    private boolean automatic;
    /** What tenants and the status page see; never internal detail. */
    @Column(name = "public_message", length = 1000)
    private String publicMessage;
    // post-incident review (BP-74 step 6)
    @Column(name = "review_due")
    private LocalDate reviewDue;
    @Column(name = "root_cause", length = 4000)
    private String rootCause;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
}
