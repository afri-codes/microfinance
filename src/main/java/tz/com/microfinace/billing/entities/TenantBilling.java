package tz.com.microfinace.billing.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An institution's billing standing (BP-02). A new institution starts on a trial; once it signs up (converted) it is
 * invoiced monthly. An institution without this record (onboarded before billing) is treated as converted.
 */
@Entity
@Table(name = "tenant_billing", uniqueConstraints = @UniqueConstraint(name = "uk_tenant_billing_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class TenantBilling extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "trial_ends_on")
    private LocalDate trialEndsOn;
    @Column(nullable = false)
    private Boolean converted = false;
    @Column(name = "converted_at")
    private LocalDateTime convertedAt;
    @Column(name = "converted_by")
    private UUID convertedBy;
    /** Days after an invoice's due date before the institution becomes read-only. */
    @Column(name = "grace_days", nullable = false)
    private Integer graceDays = 14;
    @Column(name = "billing_email", length = 150)
    private String billingEmail;
    /** A downgrade waits for the next billing month (BP-02 step 4). */
    @Column(name = "pending_plan_code", length = 30)
    private String pendingPlanCode;
    @Column(name = "pending_plan_from")
    private java.time.LocalDate pendingPlanFrom;
}
