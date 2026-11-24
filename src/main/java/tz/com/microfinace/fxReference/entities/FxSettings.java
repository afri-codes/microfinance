package tz.com.microfinace.fxReference.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** An institution's FX policy: the spread on customer conversions and the revaluation accounts (BP-53). */
@Entity
@Table(name = "fx_settings", uniqueConstraints = @UniqueConstraint(name = "uq_fx_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class FxSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Percent added to (customer buys) or taken from (customer sells) the mid rate. */
    @Column(name = "spread_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal spreadPercent = BigDecimal.ONE;
    @Column(name = "gain_account", nullable = false, length = 20)
    private String gainAccount = "4600";
    @Column(name = "loss_account", nullable = false, length = 20)
    private String lossAccount = "5600";
}
