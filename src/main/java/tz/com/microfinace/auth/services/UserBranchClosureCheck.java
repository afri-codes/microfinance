package tz.com.microfinace.auth.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitClosureCheck;

import java.util.Optional;
import java.util.UUID;

/** A branch is not closed while user accounts still belong to it. */
@Component
@RequiredArgsConstructor
public class UserBranchClosureCheck implements OrgUnitClosureCheck {
    private final UserRepository userRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, UUID orgUnitId) {
        long users = userRepository.countByTenantIdAndBranchIdAndApprovalStatusNot(tenantId, orgUnitId, ApprovalStatus.REJECTED);
        return users == 0 ? Optional.empty() : Optional.of(users + " user account(s) still belong to it");
    }
}
