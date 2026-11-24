package tz.com.microfinace.fieldOps.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.time.LocalDate;
import java.util.UUID;

/** An officer covering a territory or village centre (BP-03 step 4). Current while validTo is null. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "field_assignments", indexes = {@Index(name = "idx_field_assignments_officer", columnList = "tenant_id, officer_user_id"),
        @Index(name = "idx_field_assignments_unit", columnList = "tenant_id, org_unit_id")})
public class FieldAssignment extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "officer_user_id", nullable = false)
    private UUID officerUserId;
    @Column(name = "org_unit_id", nullable = false)
    private UUID orgUnitId;
    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;
    @Column(name = "valid_to")
    private LocalDate validTo;

    public boolean isCurrent() {
        return validTo == null;
    }
}
