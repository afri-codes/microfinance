package tz.com.microfinace.auth.users.services;





import afristudio.users.entities.Permission;

import java.util.List;

public interface RolePermissionService {
    List<Permission> getPermissions();
    List<Permission> getPermissions(List<String> services);

    List<Permission> saveAll(List<Permission> permissions);
}
