package tz.com.microfinace.migration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.migration.entities.MigrationBatch;
import tz.com.microfinace.migration.entities.MigrationStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MigrationBatchRepository extends JpaRepository<MigrationBatch, UUID> {
    Optional<MigrationBatch> findByIdAndTenantId(UUID id, UUID tenantId);

    List<MigrationBatch> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndStatusIn(UUID tenantId, Collection<MigrationStatus> statuses);
}
