package tz.com.microfinace.riskScoring.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.riskScoring.entities.Scorecard;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScorecardRepository extends JpaRepository<Scorecard, UUID> {
    Optional<Scorecard> findFirstByTenantIdAndStatusOrderByVersionDesc(UUID tenantId, Scorecard.Status status);

    Optional<Scorecard> findFirstByTenantIdOrderByVersionDesc(UUID tenantId);

    Optional<Scorecard> findByTenantIdAndVersion(UUID tenantId, int version);

    List<Scorecard> findByTenantIdOrderByVersionDesc(UUID tenantId);
}
