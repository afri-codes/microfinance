package tz.com.microfinace.socialPerformance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.socialPerformance.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClimateRuleRepository extends JpaRepository<ClimateRule, UUID> {
    List<ClimateRule> findByTenantIdAndActiveTrue(UUID tenantId);
    Optional<ClimateRule> findByIdAndTenantId(UUID id, UUID tenantId);
}
