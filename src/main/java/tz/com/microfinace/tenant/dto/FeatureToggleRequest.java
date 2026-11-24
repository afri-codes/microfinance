package tz.com.microfinace.tenant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class FeatureToggleRequest {
    @NotBlank
    private String featureCode;
    @NotNull
    private Boolean enabled;
}
