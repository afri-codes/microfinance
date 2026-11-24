package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.CustomerStatus;

import java.time.LocalDate;

/** BLOCKED, BLACKLISTED, ACTIVE (to lift a block or blacklist), DECEASED or CLOSED; applied after approval. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class StatusChangeDto {
    @NotNull
    private CustomerStatus status;
    @NotBlank
    @Size(max = 500)
    private String reason;
    /** BLOCKED only: when the block ends by itself. */
    @Future
    private LocalDate expiresAt;
}
