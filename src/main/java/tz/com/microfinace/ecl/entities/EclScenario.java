package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A forward-looking scenario (BR-33): its weight and how it moves PD and LGD; the weights add up to 100. */
@Entity
@Table(name = "ecl_scenarios", indexes = @Index(name = "ix_ecl_scenarios_tenant", columnList = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class EclScenario extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 40)
    private String name;
    @Column(name = "weight_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal weightPercent;
    @Column(name = "pd_multiplier", nullable = false, precision = 9, scale = 4)
    private BigDecimal pdMultiplier;
    @Column(name = "lgd_multiplier", nullable = false, precision = 9, scale = 4)
    private BigDecimal lgdMultiplier;
}
