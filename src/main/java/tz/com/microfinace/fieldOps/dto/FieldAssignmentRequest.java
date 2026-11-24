package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class FieldAssignmentRequest {
    @NotNull
    private UUID officerUserId;
    /** A branch, service centre or village centre. */
    @NotNull
    private UUID orgUnitId;
    /** Defaults to today. */
    private LocalDate validFrom;
}
