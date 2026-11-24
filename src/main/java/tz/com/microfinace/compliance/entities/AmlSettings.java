package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An institution's real-time AML scenarios and thresholds (BR-23, BR-38), amounts in the base currency. Changes are
 * proposed and approved by another person (BP-61 controls); each approval is a new rule version.
 */
@Entity
@Table(name = "aml_settings", uniqueConstraints = @UniqueConstraint(name = "uq_aml_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class AmlSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "rule_version", nullable = false)
    private int ruleVersion = 1;
    /** Cash at or above this is a large cash transaction (and a cash transaction report). */
    @Column(name = "cash_threshold", nullable = false, precision = 19, scale = 2)
    private BigDecimal cashThreshold = new BigDecimal("10000000");
    /** Cash deposits from this percentage of the threshold count towards structuring. */
    @Column(name = "structuring_floor_percent", nullable = false)
    private int structuringFloorPercent = 80;
    @Column(name = "structuring_count", nullable = false)
    private int structuringCount = 3;
    /** More transactions than this in 24 hours is velocity. */
    @Column(name = "velocity_count", nullable = false)
    private int velocityCount = 10;
    /** Money out soon after money in: from this amount. */
    @Column(name = "rapid_minimum", nullable = false, precision = 19, scale = 2)
    private BigDecimal rapidMinimum = new BigDecimal("1000000");
    @Column(name = "dormant_days", nullable = false)
    private int dormantDays = 180;
    @Column(name = "dormant_minimum", nullable = false, precision = 19, scale = 2)
    private BigDecimal dormantMinimum = new BigDecimal("500000");
    @Column(name = "alert_score", nullable = false)
    private int alertScore = 30;
    /** Outbound payments from this score are held for review. */
    @Column(name = "hold_score", nullable = false)
    private int holdScore = 60;
    /** Outbound payments from this score are refused. */
    @Column(name = "block_score", nullable = false)
    private int blockScore = 90;
    /** Time a compliance officer has to decide a held payment (BP-61 step 5). */
    @Column(name = "hold_sla_minutes", nullable = false)
    private int holdSlaMinutes = 120;
    /** The institution's id at the FIU (goAML rentity_id). */
    @Column(name = "fiu_entity_id", length = 40)
    private String fiuEntityId;
    /** A change waiting for a second person: the proposed settings as JSON. */
    @Column(name = "pending_change", length = 4000)
    private String pendingChange;
    @Column(name = "pending_by")
    private UUID pendingBy;
    @Column(name = "pending_at")
    private LocalDateTime pendingAt;
}
