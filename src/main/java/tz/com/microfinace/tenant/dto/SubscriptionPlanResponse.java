package tz.com.microfinace.tenant.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.tenant.entities.SubscriptionPlan;
import tz.com.microfinace.tenant.entities.TenancyModel;

import java.math.BigDecimal;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Limits that are null are unlimited. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SubscriptionPlanResponse {
    private UUID id;
    private String code;
    private String name;
    private TenancyModel tenancyModel;
    private Integer maxClients;
    private Integer maxLoans;
    private Integer maxBranches;
    private Integer maxUsers;
    private Integer maxSmsPerMonth;
    private Integer maxStorageMb;
    private Integer maxApiCallsPerDay;
    private BigDecimal price;
    private String currency;
    private Set<String> features;

    public static SubscriptionPlanResponse from(SubscriptionPlan p) {
        return new SubscriptionPlanResponse(p.getId(), p.getCode(), p.getName(), p.getTenancyModel(), p.getMaxClients(),
                p.getMaxLoans(), p.getMaxBranches(), p.getMaxUsers(), p.getMaxSmsPerMonth(), p.getMaxStorageMb(),
                p.getMaxApiCallsPerDay(), p.getPrice(), p.getCurrency(), new TreeSet<>(p.getFeatures()));
    }
}
