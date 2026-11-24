package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.kyc.entities.KycTier;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Submit for review at a tier; the documents for that tier must be attached. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KycSubmitRequest {
    @NotNull
    private KycTier tier;
    /** Required for ENHANCED: where the customer's money comes from. */
    @Size(max = 1000)
    private String sourceOfFunds;
}
