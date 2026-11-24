package tz.com.microfinace.fieldOps.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.fieldOps.entities.FieldAssignment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FieldAssignmentRepository extends JpaRepository<FieldAssignment, UUID> {
    Optional<FieldAssignment> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FieldAssignment> findByTenantIdAndOfficerUserIdAndValidToIsNull(UUID tenantId, UUID officerUserId);

    List<FieldAssignment> findByTenantIdAndOrgUnitIdAndValidToIsNull(UUID tenantId, UUID orgUnitId);

    boolean existsByTenantIdAndOfficerUserIdAndOrgUnitIdAndValidToIsNull(UUID tenantId, UUID officerUserId, UUID orgUnitId);
}
