package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.AccessChangeRequestRepository;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class AccessChangeServiceImpl implements AccessChangeService {
    private final AccessChangeRequestRepository requestRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional
    public AccessChangeRequest open(AccessChangeType type, UUID targetId, Set<UUID> ids, String reason, AuthContext ctx) {
        if (type == AccessChangeType.USER_ROLES) {
            resolveRoles(ids, ctx.tenantId());
        } else {
            resolvePermissions(ids, ctx.tenantId());
        }
        requestRepository.findFirstByChangeTypeAndTargetIdAndStatus(type, targetId, ApprovalStatus.PENDING_APPROVAL).ifPresent(open -> {
            throw new AfriException("A change for this " + (type == AccessChangeType.USER_ROLES ? "user" : "role")
                    + " is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        });
        AccessChangeRequest request = new AccessChangeRequest();
        request.setChangeType(type);
        request.setTargetId(targetId);
        request.setTenantId(ctx.tenantId());
        request.setRequestedIds(new HashSet<>(ids));
        request.setReason(reason);
        request.setStatus(ApprovalStatus.PENDING_APPROVAL);
        request.setCreatedBy(ctx.userId());
        log.info("{} change for {} requested by {}", type, targetId, ctx.userId());
        return requestRepository.save(request);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AccessChangeRequestResponse> getRequests(ApprovalStatus status, Pageable pageable, AuthContext ctx) {
        return requestRepository.findInTenant(ctx.tenantId(), status, pageable).map(AccessChangeRequestResponse::from);
    }

    @Override
    @Transactional
    public AccessChangeRequestResponse approve(UUID requestId, String comment, AuthContext ctx) {
        AccessChangeRequest request = find(requestId, ctx);
        decide(request, true, comment, ctx);
        return AccessChangeRequestResponse.from(request);
    }

    @Override
    @Transactional
    public AccessChangeRequestResponse reject(UUID requestId, String comment, AuthContext ctx) {
        AccessChangeRequest request = find(requestId, ctx);
        decide(request, false, comment, ctx);
        return AccessChangeRequestResponse.from(request);
    }

    @Override
    @Transactional
    public void decide(AccessChangeRequest request, boolean approve, String comment, AuthContext ctx) {
        request.decide(ctx.userId(), approve, comment, LocalDateTime.now());
        if (approve) {
            apply(request);
        }
        requestRepository.save(request);
        log.info("{} change {} {} by {}", request.getChangeType(), request.getId(), request.getStatus(), ctx.userId());
    }

    /** New permissions take effect from the user's next token refresh (access tokens live at most minutes). */
    private void apply(AccessChangeRequest request) {
        if (request.getChangeType() == AccessChangeType.USER_ROLES) {
            User user = userRepository.findInTenant(request.getTargetId(), request.getTenantId())
                    .orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
            user.setRoles(new ArrayList<>(resolveRoles(request.getRequestedIds(), request.getTenantId())));
            user.setUpdatedBy(request.getDecidedBy());
            userRepository.save(user);
        } else {
            Role role = roleRepository.findInTenant(request.getTargetId(), request.getTenantId())
                    .orElseThrow(() -> new AfriException("Role not found", ResponseEnum.NOT_FOUND));
            role.setPermissions(new HashSet<>(resolvePermissions(request.getRequestedIds(), request.getTenantId())));
            role.setUpdatedBy(request.getDecidedBy());
            roleRepository.save(role);
        }
    }

    private AccessChangeRequest find(UUID requestId, AuthContext ctx) {
        return requestRepository.findInTenant(requestId, ctx.tenantId())
                .orElseThrow(() -> new AfriException("Change request not found", ResponseEnum.NOT_FOUND));
    }

    private List<Role> resolveRoles(Set<UUID> ids, UUID tenantId) {
        List<Role> roles = roleRepository.findAllInTenant(ids, tenantId);
        if (roles.size() != ids.size()) {
            throw new AfriException("One or more roles do not exist in this institution", ResponseEnum.VALIDATION_ERROR);
        }
        return roles;
    }

    private List<Permission> resolvePermissions(Set<UUID> ids, UUID tenantId) {
        List<Permission> permissions = permissionRepository.findAllById(ids);
        if (permissions.size() != ids.size()) {
            throw new AfriException("One or more permissions do not exist", ResponseEnum.VALIDATION_ERROR);
        }
        // Platform powers (tenant onboarding, suspension) stay with the platform operator
        if (tenantId != null && permissions.stream().anyMatch(p -> p.getScope() == PermissionScope.PLATFORM)) {
            throw new AfriException("Platform permissions cannot be granted inside an institution", ResponseEnum.FORBIDDEN);
        }
        return permissions;
    }
}
