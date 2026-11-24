package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.auth.entities.Role;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RoleRepository extends JpaRepository<Role, UUID> {
    String IN_TENANT = "(r.tenantId = :tenantId or (:tenantId is null and r.tenantId is null))";

    @Query("select r from Role r where " + IN_TENANT + " order by r.roleName")
    List<Role> findInTenant(@Param("tenantId") UUID tenantId);

    @Query("select r from Role r where r.id = :id and " + IN_TENANT)
    Optional<Role> findInTenant(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    @Query("select r from Role r where r.id in :ids and " + IN_TENANT)
    List<Role> findAllInTenant(@Param("ids") Collection<UUID> ids, @Param("tenantId") UUID tenantId);

    @Query("select r from Role r where lower(r.roleName) = lower(:name) and " + IN_TENANT)
    Optional<Role> findByNameInTenant(@Param("name") String name, @Param("tenantId") UUID tenantId);
}
