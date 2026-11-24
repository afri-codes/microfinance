package tz.com.microfinace.DocumentManagement.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.DocumentManagement.entities.Upload;

import java.util.Optional;
import java.util.UUID;

/** Lookups are always within one tenant; a null tenantId means the platform operator's own files. */
@Repository
public interface UploadRepository extends JpaRepository<Upload, UUID> {
    String IN_TENANT = "(u.tenantId = :tenantId or (:tenantId is null and u.tenantId is null))";

    @Query("select u from Upload u where u.id = :id and " + IN_TENANT)
    Optional<Upload> findInTenant(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    @Query("select u from Upload u where u.fileName = :fileName and " + IN_TENANT)
    Optional<Upload> findByFileNameInTenant(@Param("fileName") String fileName, @Param("tenantId") UUID tenantId);
}
