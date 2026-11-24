package tz.com.microfinace.tenant.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.tenant.entities.InstitutionType;
import tz.com.microfinace.tenant.entities.TenancyModel;
import tz.com.microfinace.tenant.entities.Tenant;
import tz.com.microfinace.tenant.entities.TenantAdministrator;
import tz.com.microfinace.tenant.entities.TenantStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TenantResponse {
    private UUID id;
    private String code;
    private String legalName;
    private InstitutionType institutionType;
    private String licenceNo;
    private String regulator;
    private String countryCode;
    private String homeRegion;
    private TenantStatus status;
    private String statusReason;
    private String planCode;
    private TenancyModel tenancyModel;
    private String contactName;
    private String contactEmail;
    private String contactPhone;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID activatedBy;
    private LocalDateTime activatedAt;
    private List<String> administratorEmails;

    public static TenantResponse from(Tenant t) {
        return new TenantResponse(t.getId(), t.getCode(), t.getLegalName(), t.getInstitutionType(), t.getLicenceNo(),
                t.getRegulator(), t.getCountryCode(), t.getHomeRegion(), t.getStatus(), t.getStatusReason(),
                t.getPlan().getCode(), t.getPlan().getTenancyModel(), t.getContactName(), t.getContactEmail(),
                t.getContactPhone(), t.getCreatedBy(), t.getCreatedAt(), t.getActivatedBy(), t.getActivatedAt(),
                t.getAdministrators().stream().map(TenantAdministrator::getEmail).toList());
    }
}
