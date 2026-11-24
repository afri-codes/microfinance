package tz.com.microfinace.tenant.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.tenant.entities.InstitutionType;

import java.util.ArrayList;
import java.util.List;

/** FR-TEN-01: legal profile, licence, country, regulator, contacts; FR-TEN-02: plan. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CreateTenantRequest {
    @NotBlank
    @Pattern(regexp = "[a-z0-9][a-z0-9-]{2,39}", message = "3-40 lowercase letters, digits or hyphens")
    private String code;
    @NotBlank
    @Size(max = 200)
    private String legalName;
    @NotNull
    private InstitutionType institutionType;
    @Size(max = 80)
    private String licenceNo;
    @Size(max = 120)
    private String regulator;
    @NotBlank
    @Pattern(regexp = "[A-Z]{2}", message = "Use an ISO 3166 country code, e.g. TZ")
    private String countryCode;
    @NotBlank
    @Size(max = 20)
    private String homeRegion;
    @NotBlank
    private String planCode;
    @Size(max = 200)
    private String contactName;
    @NotBlank
    @Email
    private String contactEmail;
    @Size(max = 30)
    @Pattern(regexp = "\\+?[0-9 ]*", message = "Digits only, optionally starting with +")
    private String contactPhone;
    /**
     * Accounts created when the tenant is activated, each with an activation link. Give at least two: every approval
     * inside the institution needs a second person. Empty means the contact person becomes the only administrator.
     */
    @Size(max = 5)
    private List<@Valid AdministratorDto> administrators = new ArrayList<>();
    @NotNull
    @Valid
    private TenantSettingsDto settings;
    @Valid
    private TenantBrandingDto branding;
}
