package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A fiscal month (yyyy-MM). Created when first posted to or closed. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "fiscal_periods", uniqueConstraints = @UniqueConstraint(name = "uq_fiscal_periods_tenant_period", columnNames = {"tenant_id", "period"}))
public class FiscalPeriod extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** yyyy-MM */
    @Column(nullable = false, length = 7)
    private String period;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PeriodStatus status;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "reopened_by")
    private UUID reopenedBy;
    @Column(name = "reopened_at")
    private LocalDateTime reopenedAt;
    @Column(name = "reopen_reason", length = 500)
    private String reopenReason;
    /** Times the period was closed; numbers the year-end entry when a reopened year-end period is closed again. */
    @Column(name = "close_count", nullable = false)
    private int closeCount;
    /** Year-end closing entry posted when this period closed, if it ends the fiscal year. */
    @Column(name = "year_end_entry_id")
    private UUID yearEndEntryId;

    public boolean isClosed() {
        return status == PeriodStatus.CLOSED;
    }
}
