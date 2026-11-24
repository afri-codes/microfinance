package tz.com.microfinace.auth.users.repositories;

import afristudio.users.entities.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByTypeAndRoleName(Integer i, String name);

    @Query("SELECT r FROM Role r WHERE r.type = :type and r.roleName in (:defaultRoleNames)")
    List<Role> findDefaultRoles(Integer type, List<String> defaultRoleNames);

    Optional<Role> findByRoleName(String roleName);
}
