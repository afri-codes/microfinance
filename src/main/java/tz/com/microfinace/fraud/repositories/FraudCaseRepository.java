package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudCase;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FraudCaseRepository extends JpaRepository<FraudCase, UUID> {
    Optional<FraudCase> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FraudCase> findByTenantIdAndStatusIn(UUID tenantId, Collection<FraudCase.Status> statuses);

    List<FraudCase> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndCaseNo(UUID tenantId, String caseNo);
}
