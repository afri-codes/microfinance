package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudAlert;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FraudAlertRepository extends JpaRepository<FraudAlert, UUID> {
    Optional<FraudAlert> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<FraudAlert> findByTenantIdAndDedupeKey(UUID tenantId, String dedupeKey);

    List<FraudAlert> findByTenantIdAndStatusInOrderByScoreDescCreatedAtDesc(UUID tenantId, Collection<FraudAlert.Status> statuses);

    List<FraudAlert> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<FraudAlert> findByCaseIdOrderByCreatedAt(UUID caseId);

    boolean existsByTenantIdAndAlertNo(UUID tenantId, String alertNo);
}
