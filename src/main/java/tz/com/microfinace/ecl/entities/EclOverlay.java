package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A management adjustment to a run (BP-54): an amount added to (or taken from) the modelled ECL of a branch, product
 * or stage, with a reason and an expiry. Carried into later runs until it expires; approved with the run.
 */
@Entity
@Table(name = "ecl_overlays", indexes = @Index(name = "ix_ecl_overlays_run", columnList = "run_id"))
@Getter
@Setter
@NoArgsConstructor
public class EclOverlay extends BaseEntity<UUID> {
    @Column(name = "run_id", nullable = false)
    private UUID runId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Empty = spread over the branches in proportion to their ECL in scope. */
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(name = "product_id")
    private UUID productId;
    private Integer stage;
    /** Base currency; negative reduces the allowance. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "expires_on", nullable = false)
    private LocalDate expiresOn;
    /** The overlay of an earlier run this one continues. */
    @Column(name = "carried_from_id")
    private UUID carriedFromId;
}
