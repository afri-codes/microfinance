package tz.com.microfinace.product.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** One step in a product's history with the version content before and after it (as JSON). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "product_changes", indexes = @Index(name = "idx_product_changes_product", columnList = "product_id, created_at"))
public class ProductChange extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(name = "version_no")
    private Integer versionNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductChangeAction action;
    @Column(name = "before_json", columnDefinition = "text")
    private String before;
    @Column(name = "after_json", columnDefinition = "text")
    private String after;
    @Column(length = 1000)
    private String comment;
}
