package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Merge the customer in the path (the duplicate) into survivorId; applied after approval (FR-CUS-12). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class MergeDto {
    @NotNull
    private UUID survivorId;
    @NotBlank
    @Size(max = 500)
    private String reason;
}
