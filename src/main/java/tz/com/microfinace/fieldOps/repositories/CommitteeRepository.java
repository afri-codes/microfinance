package tz.com.microfinace.fieldOps.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.fieldOps.entities.Committee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CommitteeRepository extends JpaRepository<Committee, UUID> {
    Optional<Committee> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Committee> findByTenantIdOrderByName(UUID tenantId);

    boolean existsByTenantIdAndOrgUnitIdAndActiveTrue(UUID tenantId, UUID orgUnitId);
}
