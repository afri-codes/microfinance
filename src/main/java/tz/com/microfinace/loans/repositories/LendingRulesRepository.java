package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.LendingRules;

import java.util.Optional;
import java.util.UUID;

public interface LendingRulesRepository extends JpaRepository<LendingRules, UUID> {
    Optional<LendingRules> findByTenantId(UUID tenantId);
}
