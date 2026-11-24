package tz.com.microfinace.delinquency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.delinquency.entities.SavingsOffset;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SavingsOffsetRepository extends JpaRepository<SavingsOffset, UUID> {
    Optional<SavingsOffset> findByIdAndTenantId(UUID id, UUID tenantId);

    List<SavingsOffset> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, SavingsOffset.Status status);

    List<SavingsOffset> findByCaseIdOrderByCreatedAt(UUID caseId);
}
