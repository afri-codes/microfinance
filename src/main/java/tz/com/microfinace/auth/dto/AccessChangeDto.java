package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;
import java.util.UUID;

/** The complete new set of roles for a user (or permissions for a role), with the reason for the change. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccessChangeDto {
    @NotEmpty(message = "At least one id must be provided")
    private Set<UUID> ids;
    @NotBlank(message = "Reason must be provided")
    @Size(max = 500)
    private String reason;
}
