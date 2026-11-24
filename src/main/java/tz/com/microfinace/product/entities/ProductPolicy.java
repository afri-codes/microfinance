package tz.com.microfinace.product.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** An institution's pricing limits (regulatory caps); a version breaching them cannot be submitted or published (FR-PRD-07). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "product_policies", uniqueConstraints = @UniqueConstraint(name = "uq_product_policies_tenant", columnNames = "tenant_id"))
public class ProductPolicy extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Highest nominal annual loan rate, in percent; empty = no cap. */
    @Column(name = "max_loan_rate", precision = 9, scale = 4)
    private BigDecimal maxLoanRate;
    /** Highest annual percentage rate including fees, in percent; empty = no cap. */
    @Column(name = "max_apr", precision = 9, scale = 4)
    private BigDecimal maxApr;
}
