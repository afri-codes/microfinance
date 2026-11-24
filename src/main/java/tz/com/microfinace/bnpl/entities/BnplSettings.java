package tz.com.microfinace.bnpl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** How much BNPL credit a customer gets (BP-69 step 2): a first limit that grows with each plan repaid, up to a cap. */
@Entity
@Table(name = "bnpl_settings", uniqueConstraints = @UniqueConstraint(name = "uk_bnpl_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class BnplSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "entry_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal entryLimit = new BigDecimal("200000");
    @Column(name = "limit_step", nullable = false, precision = 19, scale = 2)
    private BigDecimal limitStep = new BigDecimal("100000");
    @Column(name = "max_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxLimit = new BigDecimal("1000000");
    @Column(name = "max_open_plans", nullable = false)
    private int maxOpenPlans = 2;
    @Column(name = "checkout_minutes", nullable = false)
    private int checkoutMinutes = 15;
}
