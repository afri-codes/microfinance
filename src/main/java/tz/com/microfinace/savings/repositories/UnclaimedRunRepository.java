package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.savings.entities.UnclaimedRun;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UnclaimedRunRepository extends JpaRepository<UnclaimedRun, UUID> {
    Optional<UnclaimedRun> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndRunNo(UUID tenantId, String runNo);

    boolean existsByTenantIdAndStatus(UUID tenantId, UnclaimedRun.Status status);

    List<UnclaimedRun> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
