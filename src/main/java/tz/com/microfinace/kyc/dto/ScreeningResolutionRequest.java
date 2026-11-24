package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.kyc.entities.ScreeningStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ScreeningResolutionRequest {
    /** TRUE_MATCH or FALSE_POSITIVE. */
    @NotNull
    private ScreeningStatus outcome;
    @NotBlank
    @Size(max = 500)
    private String note;
}
