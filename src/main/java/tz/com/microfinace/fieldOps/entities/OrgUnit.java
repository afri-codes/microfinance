package tz.com.microfinace.fieldOps.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A node of the institution's hierarchy (BP-03): head office, region, branch, service centre or village centre.
 * {@code path} lists the ids from the root (/root/.../this/) so a unit's whole subtree is one prefix query. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "org_units", uniqueConstraints = @UniqueConstraint(name = "uq_org_units_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = {@Index(name = "idx_org_units_tenant_parent", columnList = "tenant_id, parent_id"),
                @Index(name = "idx_org_units_tenant_path", columnList = "tenant_id, path")})
public class OrgUnit extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "parent_id")
    private UUID parentId;
    /** Ids from the root to this unit, e.g. /3f2a.../9bc1.../ ; descendants share this prefix. */
    @Column(nullable = false, length = 1000)
    private String path;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrgUnitType type;
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    /** Cost-centre segment used when posting to the general ledger; defaults to the code. */
    @Column(name = "gl_segment", nullable = false, length = 30)
    private String glSegment;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrgUnitStatus status;

    @Column(name = "address_line", length = 300)
    private String addressLine;
    @Column(length = 100)
    private String city;
    @Column(length = 100)
    private String region;
    @Column(name = "country_code", length = 2)
    private String countryCode;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Column(length = 30)
    private String phone;
    private String email;
    @Column(name = "opening_date")
    private LocalDate openingDate;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "org_unit_working_days", joinColumns = @JoinColumn(name = "org_unit_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", nullable = false)
    private Set<DayOfWeek> workingDays = new HashSet<>();

    /** Most cash the unit may hold (tills and vault together). Changes need a second person's approval. */
    @Column(name = "cash_limit", precision = 19, scale = 4)
    private BigDecimal cashLimit;
    @Column(length = 3)
    private String currency;
    @Column(name = "pending_cash_limit", precision = 19, scale = 4)
    private BigDecimal pendingCashLimit;
    @Column(name = "cash_limit_reason", length = 500)
    private String cashLimitReason;
    @Column(name = "cash_limit_requested_by")
    private UUID cashLimitRequestedBy;
    @Column(name = "cash_limit_requested_at")
    private LocalDateTime cashLimitRequestedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "close_reason", length = 500)
    private String closeReason;

    public boolean isActive() {
        return status == OrgUnitStatus.ACTIVE;
    }
}
