package tz.com.microfinace.tax.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.tax.entities.TaxRule;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaxRuleRepository extends JpaRepository<TaxRule, UUID> {
    Optional<TaxRule> findByIdAndTenantId(UUID id, UUID tenantId);

    List<TaxRule> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<TaxRule> findByTenantIdAndStatus(UUID tenantId, TaxRule.Status status);

    List<TaxRule> findByTenantIdAndStatusIn(UUID tenantId, Collection<TaxRule.Status> statuses);
}
