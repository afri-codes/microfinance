package tz.com.microfinace.fieldOps.services;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** For the loans package: the credit committee that decides for a branch (BP-20). */
public interface CommitteeDirectory {

    record CommitteeView(UUID id, String name, int quorum, Set<UUID> memberUserIds) {
    }

    /** The active committee of the branch, else of the nearest unit above it (region, head office). */
    Optional<CommitteeView> committeeFor(UUID tenantId, UUID branchId);

    /** The active committee of that type nearest above the branch (BRANCH_CREDIT, REGIONAL_CREDIT, HEAD_OFFICE_CREDIT, BOARD_CREDIT). */
    Optional<CommitteeView> committeeOfType(UUID tenantId, UUID branchId, String type);
}
