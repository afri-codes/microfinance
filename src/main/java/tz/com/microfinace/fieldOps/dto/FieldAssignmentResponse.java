package tz.com.microfinace.fieldOps.dto;

import tz.com.microfinace.fieldOps.entities.FieldAssignment;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class FieldAssignmentResponse {
    private UUID id;
    private UUID officerUserId;
    private UUID orgUnitId;
    private LocalDate validFrom;
    private LocalDate validTo;

    public static FieldAssignmentResponse from(FieldAssignment a) {
        return new FieldAssignmentResponse(a.getId(), a.getOfficerUserId(), a.getOrgUnitId(), a.getValidFrom(), a.getValidTo());
    }
}
