package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.entities.AccessChangeType;
import tz.com.microfinace.auth.entities.ApprovalStatus;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccessChangeRequestResponse {
    private UUID id;
    private AccessChangeType changeType;
    private UUID targetId;
    /** Role ids (USER_ROLES) or permission ids (ROLE_PERMISSIONS): the complete new set. */
    private Set<UUID> requestedIds;
    private String reason;
    private ApprovalStatus status;
    private UUID requestedBy;
    private LocalDateTime requestedAt;
    private UUID decidedBy;
    private LocalDateTime decidedAt;
    private String decisionComment;

    public static AccessChangeRequestResponse from(AccessChangeRequest r) {
        return new AccessChangeRequestResponse(r.getId(), r.getChangeType(), r.getTargetId(), Set.copyOf(r.getRequestedIds()),
                r.getReason(), r.getStatus(), r.getCreatedBy(), r.getCreatedAt(), r.getDecidedBy(), r.getDecidedAt(),
                r.getDecisionComment());
    }
}
