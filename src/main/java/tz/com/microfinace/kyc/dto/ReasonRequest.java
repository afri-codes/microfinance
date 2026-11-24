package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Optional comment on approval; required reason on rejection or return. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReasonRequest {
    @Size(max = 500)
    private String reason;
}
