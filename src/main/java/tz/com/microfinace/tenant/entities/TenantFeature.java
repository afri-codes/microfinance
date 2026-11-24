package tz.com.microfinace.tenant.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A feature flag for one tenant (FR-TEN-06). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tenant_features",
        uniqueConstraints = @UniqueConstraint(name = "uq_tenant_features", columnNames = {"tenant_id", "feature_code"}))
public class TenantFeature extends BaseEntity<UUID> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;
    @Column(name = "feature_code", nullable = false, length = 60)
    private String featureCode;
    @Column(name = "enabled", nullable = false)
    private Boolean enabled;
}
