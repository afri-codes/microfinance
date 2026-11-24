package tz.com.microfinace.auth.services;

import tz.com.microfinace.auth.dto.AccessChangeDto;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.dto.PermissionResponse;
import tz.com.microfinace.auth.dto.RoleDto;
import tz.com.microfinace.auth.dto.RoleResponse;

import java.util.List;
import java.util.UUID;

/** Roles of the caller's own tenant. Built-in roles (TENANT_ADMIN, PLATFORM_ADMIN) are read-only. */
public interface RoleService {

    List<RoleResponse> getRoles(AuthContext ctx);

    RoleResponse getRole(UUID roleId, AuthContext ctx);

    /** A new role starts with no permissions; they arrive through an approved change request. */
    RoleResponse createRole(RoleDto dto, AuthContext ctx);

    RoleResponse updateRole(UUID roleId, RoleDto dto, AuthContext ctx);

    RoleResponse deleteRole(UUID roleId, AuthContext ctx);

    /** Maker step: the complete new set of permissions, applied when a different user approves. */
    AccessChangeRequestResponse requestPermissionChange(UUID roleId, AccessChangeDto dto, AuthContext ctx);

    /** Permissions the caller can grant: everything for the platform, tenant-scope permissions for an institution. */
    List<PermissionResponse> getPermissions(AuthContext ctx);
}
