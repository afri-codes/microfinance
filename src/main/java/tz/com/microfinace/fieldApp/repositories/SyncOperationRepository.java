package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.SyncOperation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SyncOperationRepository extends JpaRepository<SyncOperation, UUID> {
    Optional<SyncOperation> findByTenantIdAndClientId(UUID tenantId, String clientId);

    Optional<SyncOperation> findByIdAndTenantId(UUID id, UUID tenantId);

    List<SyncOperation> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, SyncOperation.Status status);

    long countByTenantIdAndUserIdAndStatus(UUID tenantId, UUID userId, SyncOperation.Status status);
}
