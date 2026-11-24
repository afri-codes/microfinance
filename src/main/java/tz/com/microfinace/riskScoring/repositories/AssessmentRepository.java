package tz.com.microfinace.riskScoring.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.riskScoring.entities.Assessment;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssessmentRepository extends JpaRepository<Assessment, UUID> {
    Optional<Assessment> findFirstByTenantIdAndApplicationIdOrderByCreatedAtDesc(UUID tenantId, UUID applicationId);

    List<Assessment> findByTenantIdAndApplicationIdOrderByCreatedAtDesc(UUID tenantId, UUID applicationId);

    Optional<Assessment> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Assessment> findByTenantIdAndCreatedAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
