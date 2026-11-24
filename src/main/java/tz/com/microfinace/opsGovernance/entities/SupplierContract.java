package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A supplier's contract (BP-76) and which of the mandatory clauses it holds. */
@Entity
@Table(name = "ops_supplier_contracts", indexes = @Index(name = "ix_ops_supplier_contracts", columnList = "supplier_id"))
@Getter
@Setter
@NoArgsConstructor
public class SupplierContract extends BaseEntity<UUID> {
    public enum Clause { SERVICE_LEVELS, AUDIT_RIGHTS, INCIDENT_NOTIFICATION, DATA_LOCATION, TERMINATION_ASSISTANCE, SUB_PROCESSOR_APPROVAL }

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;
    @Column(nullable = false, length = 100)
    private String reference;
    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;
    @Column(name = "ends_on")
    private LocalDate endsOn;
    /** Comma-separated {@link Clause}s the contract holds. */
    @Column(nullable = false, length = 300)
    private String clauses;
    @Column(name = "incident_notification_hours")
    private Integer incidentNotificationHours;
    @Column(name = "service_level", length = 300)
    private String serviceLevel;
    @Column(name = "file_id")
    private UUID fileId;
}
