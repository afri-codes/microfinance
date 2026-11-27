package tz.com.microfinace.reporting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One figure of one branch on one closed business day (BP-34 step 11, report snapshots and data warehouse load). Written
 * by the end of day, never changed afterwards, so dashboards and trend reports read history without touching live
 * tables; a data warehouse can copy this table incrementally by business date.
 */
@Entity
@Table(name = "daily_metrics", uniqueConstraints = @UniqueConstraint(name = "uk_daily_metric", columnNames = {"tenant_id", "business_date", "branch_id", "metric"}),
        indexes = @Index(name = "ix_daily_metric_date", columnList = "tenant_id, metric, business_date"))
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class DailyMetric {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "uuid DEFAULT gen_random_uuid()")
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    /** All branches together when null. */
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 40)
    private String metric;
    @Column(nullable = false, precision = 21, scale = 4)
    private BigDecimal value;
}
