package tz.com.microfinace.fieldOps.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.util.UUID;

/** A staff member: links a user account (auth) to the unit they work at (BP-03 step 3). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "staff_profiles", uniqueConstraints = {@UniqueConstraint(name = "uq_staff_profiles_tenant_user", columnNames = {"tenant_id", "user_id"}),
        @UniqueConstraint(name = "uq_staff_profiles_tenant_employee_no", columnNames = {"tenant_id", "employee_no"})})
public class StaffProfile extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "org_unit_id", nullable = false)
    private UUID orgUnitId;
    @Column(name = "employee_no", length = 40)
    private String employeeNo;
    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;
    @Column(name = "job_title", length = 100)
    private String jobTitle;
    @Enumerated(EnumType.STRING)
    @Column(name = "staff_function", nullable = false)
    private StaffFunction staffFunction;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StaffStatus status;
}
