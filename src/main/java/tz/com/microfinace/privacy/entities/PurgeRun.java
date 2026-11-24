package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Evidence of a retention purge (BP-50 "a purge report is kept"): what was erased, what was held back and why. */
@Entity
@Table(name = "purge_runs")
@Getter
@Setter
@NoArgsConstructor
public class PurgeRun extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;
    @Column(name = "customers_erased", nullable = false)
    private int customersErased;
    @Column(name = "notifications_cleared", nullable = false)
    private int notificationsCleared;
    @Column(name = "held_back", nullable = false)
    private int heldBack;
    /** Per-customer outcome: erased, or why not (still within retention, legal hold, open products). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String details;
}
