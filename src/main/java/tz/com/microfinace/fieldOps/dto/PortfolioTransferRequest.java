package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Move every open customer of one officer to another (BP-03 step 6, BP-11 officer reassignment). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PortfolioTransferRequest {
    @NotNull
    private UUID fromOfficerUserId;
    @NotNull
    private UUID toOfficerUserId;
    @NotBlank
    @Size(max = 500)
    private String reason;
}
