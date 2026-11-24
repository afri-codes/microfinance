package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StaffTransferRequest {
    @NotNull
    private UUID toOrgUnitId;
    @NotBlank
    @Size(max = 500)
    private String reason;
    /** Officer who takes over the transferred officer's customers; required when they have any. */
    private UUID portfolioSuccessorUserId;
}
