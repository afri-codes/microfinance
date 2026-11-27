package tz.com.microfinace.tenant.entities;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** An institution using the platform (BP-01, FR-TEN-01). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tenants")
public class Tenant extends BaseEntity<UUID> {

    /** Short unique name used in sign-in and the tenant's sub-domain, e.g. "mwanga". */
    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;
    @Column(name = "legal_name", nullable = false)
    private String legalName;
    @Enumerated(EnumType.STRING)
    @Column(name = "institution_type", nullable = false)
    private InstitutionType institutionType;
    @Column(name = "licence_no")
    private String licenceNo;
    @Column(name = "regulator")
    private String regulator;
    /** ISO 3166-1 alpha-2, e.g. TZ. */
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;
    /** Region whose data centre holds this tenant's data (MF-DEV-02 section 5.3). */
    @Column(name = "home_region", nullable = false, length = 20)
    private String homeRegion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TenantStatus status;
    @Column(name = "status_reason", length = 500)
    private String statusReason;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "plan_id", nullable = false)
    private SubscriptionPlan plan;

    @Column(name = "contact_name")
    private String contactName;
    @Column(name = "contact_email", nullable = false)
    private String contactEmail;
    @Column(name = "contact_phone", length = 30)
    private String contactPhone;

    /**
     * People who get administrator accounts on activation. At least two are needed in practice: every approval inside
     * the institution (users, roles, KYC) needs someone other than the maker.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tenant_administrators", joinColumns = @JoinColumn(name = "tenant_id"))
    @OrderColumn(name = "position")
    private List<TenantAdministrator> administrators = new ArrayList<>();

    @Column(name = "activated_by")
    private UUID activatedBy;
    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    /** Checker step: a tenant goes live only when someone other than its creator activates it. */
    public void activate(UUID checker, LocalDateTime now) {
        requireStatus(Set.of(TenantStatus.PENDING));
        MakerChecker.requireDifferent(getCreatedBy(), checker);
        status = TenantStatus.ACTIVE;
        activatedBy = checker;
        activatedAt = now;
    }

    public void suspend(String reason) {
        requireStatus(Set.of(TenantStatus.ACTIVE));
        status = TenantStatus.SUSPENDED;
        statusReason = reason;
    }

    public void reactivate() {
        requireStatus(Set.of(TenantStatus.SUSPENDED));
        status = TenantStatus.ACTIVE;
        statusReason = null;
    }

    /** Ends the relationship; only from ACTIVE or SUSPENDED, and never undone. */
    public void terminate(String reason) {
        requireStatus(Set.of(TenantStatus.ACTIVE, TenantStatus.SUSPENDED));
        status = TenantStatus.TERMINATED;
        statusReason = reason;
    }

    /** Fails if the action cannot be applied in the current status. */
    public void requireCanApply(StatusAction action) {
        requireStatus(switch (action) {
            case SUSPEND -> Set.of(TenantStatus.ACTIVE);
            case REACTIVATE -> Set.of(TenantStatus.SUSPENDED);
            case TERMINATE -> Set.of(TenantStatus.ACTIVE, TenantStatus.SUSPENDED);
        });
    }

    private void requireStatus(Set<TenantStatus> allowed) {
        if (!allowed.contains(status)) {
            throw new AfriException("Tenant is " + status + "; this action needs " + allowed, ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** Segregation of duties for tenant changes (FR-TEN-08). */
    public static final class MakerChecker {
        private MakerChecker() {
        }

        public static void requireDifferent(UUID maker, UUID checker) {
            if (checker == null) {
                throw new AfriException("Approver could not be identified", ResponseEnum.AUTH_ERROR);
            }
            if (Objects.equals(maker, checker)) {
                throw new AfriException("You cannot approve a change you made", ResponseEnum.FORBIDDEN);
            }
        }
    }
}
