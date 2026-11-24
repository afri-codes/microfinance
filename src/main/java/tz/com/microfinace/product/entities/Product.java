package tz.com.microfinace.product.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A loan or savings product of an institution; its terms live in numbered versions (FR-PRD-05). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "products", uniqueConstraints = @UniqueConstraint(name = "uq_products_tenant_code", columnNames = {"tenant_id", "code"}))
public class Product extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(length = 1000)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductFamily family;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductCategory category;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductStatus status;
    @Column(name = "retired_at")
    private LocalDateTime retiredAt;
    @Column(name = "retired_by")
    private UUID retiredBy;
    @Column(name = "retire_reason", length = 500)
    private String retireReason;

    public boolean isActive() {
        return status == ProductStatus.ACTIVE;
    }
}
