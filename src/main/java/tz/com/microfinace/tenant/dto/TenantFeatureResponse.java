package tz.com.microfinace.tenant.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A feature the tenant's plan offers and whether it is switched on. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TenantFeatureResponse {
    private String featureCode;
    private Boolean enabled;
}
