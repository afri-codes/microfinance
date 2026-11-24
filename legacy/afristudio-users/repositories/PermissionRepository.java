package tz.com.microfinace.auth.users.repositories;

import afristudio.users.entities.Permission;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PermissionRepository extends JpaRepository<Permission, UUID> {

    @Modifying
    @Transactional
    @Query(value = "INSERT INTO permission (id, code, description, name, created_at, updated_at, service_name) " +
            "VALUES (:#{#permission.id}, :#{#permission.code}, :#{#permission.description}, :#{#permission.name}, :#{#permission.createdAt}, :#{#permission.updatedAt}, :#{#permission.serviceName}) " +
            "ON CONFLICT DO NOTHING", nativeQuery = true)
    void bulkInsertPermissionsIgnoringErrors(List<Permission> permission);

    List<Permission> findByServiceNameIn(List<String> serviceNames);
}
