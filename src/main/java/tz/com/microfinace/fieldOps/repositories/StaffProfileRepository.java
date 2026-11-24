package tz.com.microfinace.fieldOps.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.fieldOps.entities.StaffProfile;
import tz.com.microfinace.fieldOps.entities.StaffStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface StaffProfileRepository extends JpaRepository<StaffProfile, UUID> {
    Optional<StaffProfile> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<StaffProfile> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    boolean existsByTenantIdAndUserId(UUID tenantId, UUID userId);

    boolean existsByTenantIdAndEmployeeNoIgnoreCase(UUID tenantId, String employeeNo);

    List<StaffProfile> findByTenantIdOrderByFullName(UUID tenantId);

    List<StaffProfile> findByTenantIdAndOrgUnitIdOrderByFullName(UUID tenantId, UUID orgUnitId);

    boolean existsByTenantIdAndOrgUnitIdAndStatus(UUID tenantId, UUID orgUnitId, StaffStatus status);
}
