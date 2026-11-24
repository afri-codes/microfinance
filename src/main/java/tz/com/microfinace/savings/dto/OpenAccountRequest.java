package tz.com.microfinace.savings.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.savings.entities.Mandate;
import tz.com.microfinace.savings.entities.MaturityInstruction;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Open an account for an active customer whose KYC is approved (BP-12). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class OpenAccountRequest {
    @NotNull
    private UUID customerId;
    @NotNull
    private UUID productId;
    /** Default: the customer's branch. */
    private UUID branchId;
    /** Fixed deposits and locked savings: months, within the product's range. */
    @Min(1) @Max(600)
    private Integer termMonths;
    /** Fixed deposits and locked savings; default RELEASE. */
    private MaturityInstruction maturityInstruction;
    /** Default SINGLE, or ANY_ONE for joint customers. */
    private Mandate mandate;
    @Size(max = 150)
    private String nomineeName;
    @Size(max = 30)
    private String nomineePhone;
    @Size(max = 50)
    private String nomineeRelationship;
}
