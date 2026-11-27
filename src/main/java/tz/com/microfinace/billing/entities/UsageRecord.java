package tz.com.microfinace.billing.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Metered usage of one institution for one month (BP-02), taken at the month's end; the basis of its invoice. */
@Entity
@Table(name = "billing_usage", uniqueConstraints = @UniqueConstraint(name = "uk_billing_usage_month", columnNames = {"tenant_id", "period"}))
@Getter
@Setter
@NoArgsConstructor
public class UsageRecord extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** yyyy-MM */
    @Column(nullable = false, length = 7)
    private String period;
    @Column(name = "plan_code", length = 40)
    private String planCode;
    @Column(nullable = false)
    private Long clients;
    @Column(name = "active_loans", nullable = false)
    private Long activeLoans;
    @Column(nullable = false)
    private Long branches;
    @Column(nullable = false)
    private Long users;
    @Column(name = "sms_sent", nullable = false)
    private Long smsSent;
    @Column(name = "storage_mb", nullable = false)
    private Long storageMb;
    /** API calls in the month (BP-02 step 1), from the daily meter. */
    @Column(name = "api_calls")
    private Long apiCalls;
}
