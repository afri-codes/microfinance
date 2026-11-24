package tz.com.microfinace.auth.entities;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A pending change to who can do what (FR-IAM-04, US-02-04): the roles of a user or the permissions of a role.
 * Nothing changes until someone other than the maker (createdBy) approves.
 */
@Entity
@Table(name = "access_change_requests")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class AccessChangeRequest extends BaseEntity<UUID> {
    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false)
    private AccessChangeType changeType;
    /** The user (USER_ROLES) or role (ROLE_PERMISSIONS) being changed. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;
    @Column(name = "tenant_id")
    private UUID tenantId;
    /** Role ids or permission ids: the complete new set, not a difference. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "access_change_request_items", joinColumns = @JoinColumn(name = "request_id"))
    @Column(name = "item_id", nullable = false)
    private Set<UUID> requestedIds = new HashSet<>();
    @Column(length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApprovalStatus status;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;

    public void decide(UUID checker, boolean approve, String comment, LocalDateTime now) {
        if (status != ApprovalStatus.PENDING_APPROVAL) {
            throw new AfriException("This request was already " + status, ResponseEnum.VALIDATION_ERROR);
        }
        requireDifferent(getCreatedBy(), checker);
        status = approve ? ApprovalStatus.APPROVED : ApprovalStatus.REJECTED;
        decidedBy = checker;
        decidedAt = now;
        decisionComment = comment;
    }

    /** Segregation of duties: whoever made a change can never approve it. */
    public static void requireDifferent(UUID maker, UUID checker) {
        if (checker == null) {
            throw new AfriException("Approver could not be identified", ResponseEnum.AUTH_ERROR);
        }
        if (Objects.equals(maker, checker)) {
            throw new AfriException("You cannot approve a change you made", ResponseEnum.FORBIDDEN);
        }
    }
}
