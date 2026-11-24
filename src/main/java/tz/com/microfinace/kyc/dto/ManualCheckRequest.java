package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.kyc.entities.CheckResult;
import tz.com.microfinace.kyc.entities.CheckType;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A check done by a KYC officer, e.g. manual ID verification when the national ID service is down (BP-08). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ManualCheckRequest {
    @NotNull
    private CheckType checkType;
    /** PASSED or FAILED. */
    @NotNull
    private CheckResult result;
    /** How it was checked, e.g. "ID seen in person and compared with NIDA slip". */
    @NotBlank
    @Size(max = 500)
    private String note;
}
