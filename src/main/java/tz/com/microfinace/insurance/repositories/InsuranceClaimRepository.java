package tz.com.microfinace.insurance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.insurance.entities.InsuranceClaim;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InsuranceClaimRepository extends JpaRepository<InsuranceClaim, UUID> {
    Optional<InsuranceClaim> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndClaimNo(UUID tenantId, String claimNo);

    boolean existsByPolicyIdAndStatusIn(UUID policyId, Collection<InsuranceClaim.Status> statuses);

    List<InsuranceClaim> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
