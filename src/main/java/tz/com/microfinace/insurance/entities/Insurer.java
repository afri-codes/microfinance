package tz.com.microfinace.insurance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A licensed insurer the institution sells cover for (BP-45); policies are registered with it by API (POST {apiUrl}/policies) or by batch file. */
@Entity
@Table(name = "insurers")
@Getter
@Setter
@NoArgsConstructor
public class Insurer extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "licence_ref", nullable = false, length = 100)
    private String licenceRef;
    @Column(name = "api_url", length = 300)
    private String apiUrl;
    @Column(name = "claims_contact", length = 200)
    private String claimsContact;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false)
    private boolean active = true;
}
