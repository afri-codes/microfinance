package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.fieldOps.entities.StaffFunction;
import tz.com.microfinace.fieldOps.entities.StaffStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Job details; moving to another unit goes through a transfer. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class StaffUpdateRequest {
    @Size(max = 40)
    private String employeeNo;
    @Size(max = 100)
    private String jobTitle;
    @NotNull
    private StaffFunction staffFunction;
    @NotNull
    private StaffStatus status;
}
