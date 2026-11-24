package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.*;
import tz.com.microfinace.auth.entities.AccessChangeType;
import tz.com.microfinace.auth.entities.PermissionScope;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class RoleServiceImpl implements RoleService {
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final AccessChangeService accessChangeService;

    @Override
    @Transactional(readOnly = true)
    public List<RoleResponse> getRoles(AuthContext ctx) {
        return roleRepository.findInTenant(ctx.tenantId()).stream().map(RoleResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public RoleResponse getRole(UUID roleId, AuthContext ctx) {
        return RoleResponse.from(find(roleId, ctx));
    }

    @Override
    @Transactional
    public RoleResponse createRole(RoleDto dto, AuthContext ctx) {
        String name = dto.getName().trim();
        requireNameFree(name, null, ctx);
        Role role = Role.builder()
                .roleName(name)
                .description(dto.getDescription())
                .status(1)
                .tenantId(ctx.tenantId())
                .build();
        role.setCreatedBy(ctx.userId());
        log.info("Role {} created by {}", name, ctx.userId());
        return RoleResponse.from(roleRepository.save(role));
    }

    @Override
    @Transactional
    public RoleResponse updateRole(UUID roleId, RoleDto dto, AuthContext ctx) {
        Role role = findEditable(roleId, ctx);
        String name = dto.getName().trim();
        requireNameFree(name, roleId, ctx);
        role.setRoleName(name);
        role.setDescription(dto.getDescription());
        role.setUpdatedBy(ctx.userId());
        return RoleResponse.from(roleRepository.save(role));
    }

    @Override
    @Transactional
    public RoleResponse deleteRole(UUID roleId, AuthContext ctx) {
        Role role = findEditable(roleId, ctx);
        if (userRepository.existsByRolesContaining(role)) {
            throw new AfriException("Role is assigned to users; remove it from them first", ResponseEnum.VALIDATION_ERROR);
        }
        role.setDeletedAt(LocalDateTime.now());
        role.setUpdatedBy(ctx.userId());
        log.info("Role {} deleted by {}", role.getRoleName(), ctx.userId());
        return RoleResponse.from(roleRepository.save(role));
    }

    @Override
    @Transactional
    public AccessChangeRequestResponse requestPermissionChange(UUID roleId, AccessChangeDto dto, AuthContext ctx) {
        findEditable(roleId, ctx);
        return AccessChangeRequestResponse.from(
                accessChangeService.open(AccessChangeType.ROLE_PERMISSIONS, roleId, dto.getIds(), dto.getReason(), ctx));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionResponse> getPermissions(AuthContext ctx) {
        var permissions = ctx.isPlatform() ? permissionRepository.findAllByOrderByCode()
                : permissionRepository.findByScopeOrderByCode(PermissionScope.TENANT);
        return permissions.stream().map(PermissionResponse::from).toList();
    }

    private Role find(UUID roleId, AuthContext ctx) {
        return roleRepository.findInTenant(roleId, ctx.tenantId())
                .orElseThrow(() -> new AfriException("Role not found", ResponseEnum.NOT_FOUND));
    }

    private Role findEditable(UUID roleId, AuthContext ctx) {
        Role role = find(roleId, ctx);
        if (role.isSystem()) {
            throw new AfriException("Built-in roles cannot be changed; create a new role instead", ResponseEnum.FORBIDDEN);
        }
        return role;
    }

    private void requireNameFree(String name, UUID exceptRoleId, AuthContext ctx) {
        roleRepository.findByNameInTenant(name, ctx.tenantId())
                .filter(existing -> !existing.getId().equals(exceptRoleId))
                .ifPresent(existing -> {
                    throw new AfriException("A role named '" + name + "' already exists", ResponseEnum.VALIDATION_ERROR);
                });
    }
}
