package tz.com.microfinace.tenant.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Profile fields that can change after creation. Code, country and region are fixed. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UpdateTenantRequest {
    @NotBlank
    @Size(max = 200)
    private String legalName;
    @Size(max = 80)
    private String licenceNo;
    @Size(max = 120)
    private String regulator;
    @Size(max = 200)
    private String contactName;
    @NotBlank
    @Email
    private String contactEmail;
    @Size(max = 30)
    @Pattern(regexp = "\\+?[0-9 ]*", message = "Digits only, optionally starting with +")
    private String contactPhone;
}
