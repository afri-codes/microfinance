package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * PD and LGD of a stage (BR-33), for one product or, without a product, for every product without its own. PD is the
 * yearly probability of default; the run turns it into 12-month or lifetime PD. Stage 3 loans have defaulted (PD 100%).
 */
@Entity
@Table(name = "ecl_parameters", indexes = @Index(name = "ix_ecl_parameters_tenant", columnList = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class EclParameter extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "product_id")
    private UUID productId;
    @Column(nullable = false)
    private int stage;
    @Column(name = "pd_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal pdPercent;
    @Column(name = "lgd_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal lgdPercent;
}
