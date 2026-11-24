package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A group of legal entities (FR-TEN-12): the parent's finance team runs the group close; each member is an institution
 * (tenant) with its own currency, ledger and regulator that agreed to share its ledger with the group.
 */
@Entity
@Table(name = "cons_groups", uniqueConstraints = @UniqueConstraint(name = "uq_cons_groups_code", columnNames = "code"))
@Getter
@Setter
@NoArgsConstructor
public class TenantGroup extends BaseEntity<UUID> {
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(name = "parent_tenant_id", nullable = false)
    private UUID parentTenantId;
    @Column(name = "group_currency", nullable = false, length = 3)
    private String groupCurrency;
    /** Inter-company balances closer than this (group currency) match. */
    @Column(name = "match_tolerance", nullable = false, precision = 19, scale = 4)
    private BigDecimal matchTolerance = BigDecimal.ONE;
}
