package tz.com.microfinace.auth.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.entities.AccessChangeType;
import tz.com.microfinace.auth.entities.ApprovalStatus;

import java.util.Set;
import java.util.UUID;

/** Maker-checker for role assignments and role permissions (FR-IAM-04). */
public interface AccessChangeService {

    /** Validates the requested ids now, so the checker approves something that can be applied. */
    AccessChangeRequest open(AccessChangeType type, UUID targetId, Set<UUID> ids, String reason, AuthContext ctx);

    Page<AccessChangeRequestResponse> getRequests(ApprovalStatus status, Pageable pageable, AuthContext ctx);

    AccessChangeRequestResponse approve(UUID requestId, String comment, AuthContext ctx);

    AccessChangeRequestResponse reject(UUID requestId, String comment, AuthContext ctx);

    /** Decides a request already loaded by the caller (used when a user is approved together with the initial roles). */
    void decide(AccessChangeRequest request, boolean approve, String comment, AuthContext ctx);
}
