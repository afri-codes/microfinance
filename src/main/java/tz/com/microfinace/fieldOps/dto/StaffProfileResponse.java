package tz.com.microfinace.fieldOps.dto;

import tz.com.microfinace.fieldOps.entities.StaffFunction;
import tz.com.microfinace.fieldOps.entities.StaffStatus;

import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StaffProfileResponse {
    private UUID id;
    private UUID userId;
    private String fullName;
    private UUID orgUnitId;
    private String orgUnitName;
    private String employeeNo;
    private String jobTitle;
    private StaffFunction staffFunction;
    private StaffStatus status;
    /** Newest first; filled on the single-profile view. */
    private List<StaffTransferResponse> transfers;
}
