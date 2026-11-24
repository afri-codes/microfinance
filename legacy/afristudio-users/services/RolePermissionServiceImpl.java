package tz.com.microfinace.auth.users.services;


import afristudio.users.entities.Permission;
import afristudio.users.repositories.PermissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class RolePermissionServiceImpl implements RolePermissionService{
    private final PermissionRepository permissionRepository;
    @Override
    public List<Permission> getPermissions() {
        return permissionRepository.findAll();
    }

    @Override
    public List<Permission> getPermissions(List<String> services) {
        log.info("Services {}",services);
        if(services != null && !services.isEmpty()){
            return permissionRepository.findByServiceNameIn(services);
        }
        return permissionRepository.findAll();
    }

    @Override
    public List<Permission> saveAll(List<Permission> permissions) {
        saveOrUpdatePermissions(permissions,permissionRepository.findAll());
        return permissions;

    }


    public void saveOrUpdatePermissions(List<Permission> permissions, List<Permission> existingPermissions) {
        // Map ya existing permissions kwa kutumia 'code' kama key
        Map<String, Permission> existingPermissionsMap = existingPermissions.stream()
                .collect(Collectors.toMap(Permission::getCode, Function.identity(), (existing, incoming) -> existing ));

        // Pitia permissions mpya
        for (Permission incomingPermission : permissions) {
            Permission existingPermission = existingPermissionsMap.get(incomingPermission.getCode());

            if (existingPermission != null) {
                // Kama permission ipo tayari, angalia kama kuna mabadiliko
                boolean hasChanged = !Objects.equals(existingPermission.getName(), incomingPermission.getName()) ||
                        !Objects.equals(existingPermission.getDescription(), incomingPermission.getDescription()) ||
                        !Objects.equals(existingPermission.getServiceName(), incomingPermission.getServiceName());

                if (hasChanged) {
                    // Update field zilizobadilika
                    existingPermission.setName(incomingPermission.getName());
                    existingPermission.setDescription(incomingPermission.getDescription());
                    existingPermission.setServiceName(incomingPermission.getServiceName());
                    existingPermission.setUpdatedAt(LocalDateTime.now()); // weka updatedAt upya
                    // Save update
                    permissionRepository.save(existingPermission);
                }
            } else {
                // Kama permission haipo, isave kama mpya
                permissionRepository.save(incomingPermission);
            }
        }
    }

}
