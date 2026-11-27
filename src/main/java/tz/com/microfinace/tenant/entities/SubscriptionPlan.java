package tz.com.microfinace.tenant.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A subscription plan with its limits (FR-TEN-02). A null limit means unlimited. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "subscription_plans")
public class SubscriptionPlan extends BaseEntity<UUID> {

    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;
    @Column(name = "name", nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(name = "tenancy_model", nullable = false)
    private TenancyModel tenancyModel;

    @Column(name = "max_clients")
    private Integer maxClients;
    @Column(name = "max_loans")
    private Integer maxLoans;
    @Column(name = "max_branches")
    private Integer maxBranches;
    @Column(name = "max_users")
    private Integer maxUsers;
    @Column(name = "max_sms_per_month")
    private Integer maxSmsPerMonth;
    @Column(name = "max_storage_mb")
    private Integer maxStorageMb;
    @Column(name = "max_api_calls_per_day")
    private Integer maxApiCallsPerDay;

    @Column(name = "price", nullable = false, precision = 19, scale = 4)
    private BigDecimal price;
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    // Overage (BP-02 step 3): the price of each unit used above a limit, in the plan's currency; none when null
    @Column(name = "overage_per_client", precision = 19, scale = 4)
    private BigDecimal overagePerClient;
    @Column(name = "overage_per_loan", precision = 19, scale = 4)
    private BigDecimal overagePerLoan;
    @Column(name = "overage_per_sms", precision = 19, scale = 4)
    private BigDecimal overagePerSms;
    @Column(name = "overage_per_mb", precision = 19, scale = 4)
    private BigDecimal overagePerMb;
    @Column(name = "overage_per_1000_api_calls", precision = 19, scale = 4)
    private BigDecimal overagePer1000ApiCalls;

    /** Feature codes a tenant on this plan may switch on (FR-TEN-06). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "subscription_plan_features", joinColumns = @JoinColumn(name = "plan_id"))
    @Column(name = "feature_code", length = 60)
    private Set<String> features = new HashSet<>();
}
