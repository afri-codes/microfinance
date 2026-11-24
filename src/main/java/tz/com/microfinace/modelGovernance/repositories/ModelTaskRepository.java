package tz.com.microfinace.modelGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.modelGovernance.entities.ModelTask;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModelTaskRepository extends JpaRepository<ModelTask, UUID> {
    Optional<ModelTask> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ModelTask> findByTenantIdAndClosedAtIsNullOrderByDueOn(UUID tenantId);

    boolean existsByModelIdAndVersionIdAndClosedAtIsNull(UUID modelId, UUID versionId);
}
