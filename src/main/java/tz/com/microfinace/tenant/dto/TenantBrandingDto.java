package tz.com.microfinace.tenant.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TenantBrandingDto {
    private UUID logoFileId;
    @Pattern(regexp = "#[0-9A-Fa-f]{6}", message = "Use a hex colour, e.g. #0B6E4F")
    private String primaryColor;
    @Pattern(regexp = "#[0-9A-Fa-f]{6}", message = "Use a hex colour, e.g. #0B6E4F")
    private String secondaryColor;
    @Size(max = 11)
    @Pattern(regexp = "[A-Za-z0-9 ]*", message = "SMS sender IDs allow letters, digits and spaces")
    private String smsSenderId;
    @Email
    private String emailFrom;
    @Pattern(regexp = "[a-z0-9.-]*", message = "Use a domain name, e.g. app.mwanga.co.tz")
    private String customDomain;
}
