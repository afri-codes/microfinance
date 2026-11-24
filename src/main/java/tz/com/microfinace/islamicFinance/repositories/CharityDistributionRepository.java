package tz.com.microfinace.islamicFinance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.islamicFinance.entities.CharityDistribution;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CharityDistributionRepository extends JpaRepository<CharityDistribution, UUID> {
    Optional<CharityDistribution> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndDistributionNo(UUID tenantId, String distributionNo);

    List<CharityDistribution> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
