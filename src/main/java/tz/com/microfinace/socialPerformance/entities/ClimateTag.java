package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * Green or climate-exposed (BP-66, FR-PRD-11): on a product (applies to its loans), or on a loan (by hand, which wins, or
 * by the tagging run from the product, the purpose's sector and the branch's region).
 */
@Entity
@Table(name = "sp_climate_tags", uniqueConstraints = @UniqueConstraint(name = "uq_sp_climate_tags", columnNames = {"tenant_id", "subject_type", "subject_id"}))
@Getter
@Setter
@NoArgsConstructor
public class ClimateTag extends BaseEntity<UUID> {
    public enum SubjectType { PRODUCT, LOAN }

    public enum Exposure { NONE, LOW, MEDIUM, HIGH }

    public enum Basis { MANUAL, AUTO }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 20)
    private SubjectType subjectType;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(nullable = false)
    private boolean green;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Exposure exposure = Exposure.NONE;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Basis basis;
    @Column(nullable = false, length = 500)
    private String reason;
}
