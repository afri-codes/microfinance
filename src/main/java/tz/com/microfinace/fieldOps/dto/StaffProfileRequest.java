package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.fieldOps.entities.StaffFunction;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Link a user to the unit they work at. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class StaffProfileRequest {
    /** The staff member's user account (an approved user of this institution). */
    @NotNull
    private UUID userId;
    @NotNull
    private UUID orgUnitId;
    @Size(max = 40)
    private String employeeNo;
    @Size(max = 100)
    private String jobTitle;
    @NotNull
    private StaffFunction staffFunction;
}
