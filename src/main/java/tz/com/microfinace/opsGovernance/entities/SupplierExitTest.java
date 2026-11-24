package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A test of a supplier's exit plan (BP-76): with a provider route, traffic is pinned to the secondary for the test and
 * the calls it served are counted; without one, a tabletop exercise recorded with its outcome.
 */
@Entity
@Table(name = "ops_supplier_exit_tests", indexes = @Index(name = "ix_ops_supplier_exit_tests", columnList = "supplier_id"))
@Getter
@Setter
@NoArgsConstructor
public class SupplierExitTest extends BaseEntity<UUID> {
    public enum Status { RUNNING, PASSED, FAILED }

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;
    @Column(name = "route_id")
    private UUID routeId;
    @Column(nullable = false, length = 500)
    private String scenario;
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;
    @Column(name = "ended_at")
    private LocalDateTime endedAt;
    @Column(name = "secondary_calls_before")
    private Long secondaryCallsBefore;
    @Column(name = "failed_calls_before")
    private Long failedCallsBefore;
    @Column(name = "calls_on_secondary")
    private Long callsOnSecondary;
    @Column(name = "failures_during")
    private Long failuresDuring;
    @Column(name = "minutes")
    private Long minutes;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.RUNNING;
    @Column(length = 2000)
    private String lessons;
}
