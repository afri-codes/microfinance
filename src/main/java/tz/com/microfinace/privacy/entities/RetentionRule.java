package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** An institution's retention period for a record type, overriding the country pack's default (DB retention_rules). */
@Entity
@Table(name = "retention_rules", uniqueConstraints = @UniqueConstraint(name = "uq_retention_rules", columnNames = {"tenant_id", "record_type"}))
@Getter
@Setter
@NoArgsConstructor
public class RetentionRule extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false, length = 30)
    private RecordType recordType;
    @Column(name = "period_months", nullable = false)
    private int periodMonths;
    @Column(name = "legal_reference", length = 300)
    private String legalReference;
}
