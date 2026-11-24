package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.MoratoriumBatch;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MoratoriumBatchRepository extends JpaRepository<MoratoriumBatch, UUID> {
    Optional<MoratoriumBatch> findByIdAndTenantId(UUID id, UUID tenantId);

    List<MoratoriumBatch> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndBatchNo(UUID tenantId, String batchNo);
}
