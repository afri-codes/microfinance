package tz.com.microfinace.fieldOps.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.util.UUID;

/** History of a staff member's moves between units (BP-03 step 6). createdBy made the transfer. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "staff_transfers", indexes = @Index(name = "idx_staff_transfers_profile", columnList = "staff_profile_id"))
public class StaffTransfer extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "staff_profile_id", nullable = false)
    private UUID staffProfileId;
    @Column(name = "from_org_unit_id", nullable = false)
    private UUID fromOrgUnitId;
    @Column(name = "to_org_unit_id", nullable = false)
    private UUID toOrgUnitId;
    @Column(nullable = false, length = 500)
    private String reason;
    /** Officer who took over the transferred officer's customers, if any. */
    @Column(name = "portfolio_successor_id")
    private UUID portfolioSuccessorId;
    @Column(name = "customers_reassigned", nullable = false)
    private int customersReassigned;
}
