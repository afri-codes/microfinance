package tz.com.microfinace.fieldOps.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.fieldOps.entities.OrgUnit;
import tz.com.microfinace.fieldOps.entities.OrgUnitStatus;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrgUnitRepository extends JpaRepository<OrgUnit, UUID> {
    Optional<OrgUnit> findByIdAndTenantId(UUID id, UUID tenantId);

    List<OrgUnit> findByTenantIdOrderByPath(UUID tenantId);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    boolean existsByTenantIdAndType(UUID tenantId, OrgUnitType type);

    /** The unit and everything below it. */
    @Query("select u from OrgUnit u where u.tenantId = :tenantId and u.path like concat(cast(:path as String), '%') order by u.path")
    List<OrgUnit> findSubtree(@Param("tenantId") UUID tenantId, @Param("path") String path);

    boolean existsByTenantIdAndParentIdAndStatus(UUID tenantId, UUID parentId, OrgUnitStatus status);
}
