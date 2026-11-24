package tz.com.microfinace.fieldOps.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.FieldAssignmentRequest;
import tz.com.microfinace.fieldOps.dto.FieldAssignmentResponse;

import java.util.List;
import java.util.UUID;

/** Which branches, service centres and village centres each field officer covers. */
public interface FieldAssignmentService {

    /** Current assignments, for one officer or one unit (or both). */
    List<FieldAssignmentResponse> getCurrent(UUID officerUserId, UUID orgUnitId, AuthContext ctx);

    FieldAssignmentResponse assign(FieldAssignmentRequest request, AuthContext ctx);

    /** Ends the assignment today; the record stays as history. */
    FieldAssignmentResponse end(UUID assignmentId, AuthContext ctx);
}
