package tz.com.microfinace.auth.repositories;

import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.Permission;
import tz.com.microfinace.auth.entities.PermissionScope;

import java.util.List;
import java.util.UUID;

@Repository
public interface PermissionRepository extends JpaRepository<Permission, UUID> {
    List<Permission> findByScopeOrderByCode(PermissionScope scope);

    List<Permission> findAllByOrderByCode();
}
