package tz.com.microfinace.billing.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A plan limit an institution came close to (80%) or reached (100%) in a month, told once (BP-02 step 2). */
@Entity
@Table(name = "usage_alerts", uniqueConstraints = @UniqueConstraint(name = "uk_usage_alert", columnNames = {"tenant_id", "period", "resource", "level"}))
@Getter
@Setter
@NoArgsConstructor
public class UsageAlert extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 7)
    private String period;
    @Column(nullable = false, length = 30)
    private String resource;
    /** 80 or 100. */
    @Column(nullable = false)
    private int level;
    @Column(nullable = false)
    private long used;
    @Column(name = "limit_value", nullable = false)
    private long limitValue;
}
