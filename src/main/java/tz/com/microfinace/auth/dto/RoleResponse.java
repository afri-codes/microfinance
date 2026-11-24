package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.auth.entities.Permission;
import tz.com.microfinace.auth.entities.Role;

import java.util.List;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RoleResponse {
    private UUID id;
    private String name;
    private String description;
    private boolean system;
    private UUID tenantId;
    private List<String> permissions;

    public static RoleResponse from(Role r) {
        return new RoleResponse(r.getId(), r.getRoleName(), r.getDescription(), r.isSystem(), r.getTenantId(),
                r.getPermissions().stream().map(Permission::getCode).sorted().toList());
    }
}
