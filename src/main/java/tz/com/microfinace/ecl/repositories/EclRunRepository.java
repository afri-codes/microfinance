package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.EclRun;
import tz.com.microfinace.ecl.entities.EclRunStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EclRunRepository extends JpaRepository<EclRun, UUID> {
    Optional<EclRun> findByIdAndTenantId(UUID id, UUID tenantId);

    List<EclRun> findTop36ByTenantIdOrderByAsOfDescCreatedAtDesc(UUID tenantId);

    Optional<EclRun> findFirstByTenantIdAndStatusOrderByAsOfDescApprovedAtDesc(UUID tenantId, EclRunStatus status);

    List<EclRun> findByTenantIdAndStatus(UUID tenantId, EclRunStatus status);

    boolean existsByTenantIdAndRunNo(UUID tenantId, String runNo);
}
