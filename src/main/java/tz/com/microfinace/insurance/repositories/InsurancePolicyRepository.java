package tz.com.microfinace.insurance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.insurance.entities.InsurancePolicy;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InsurancePolicyRepository extends JpaRepository<InsurancePolicy, UUID> {
    Optional<InsurancePolicy> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndPolicyRef(UUID tenantId, String policyRef);

    boolean existsByLoanIdAndCoverId(UUID loanId, UUID coverId);

    List<InsurancePolicy> findByLoanId(UUID loanId);

    List<InsurancePolicy> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, InsurancePolicy.Status status);

    List<InsurancePolicy> findByTenantIdAndInsurerIdAndRemittanceIdIsNullAndStatusIn(UUID tenantId, UUID insurerId, Collection<InsurancePolicy.Status> statuses);

    List<InsurancePolicy> findByTenantIdAndRemittanceIdIsNull(UUID tenantId);

    List<InsurancePolicy> findByRemittanceId(UUID remittanceId);

    List<InsurancePolicy> findByTenantIdAndStatusAndEndDateBefore(UUID tenantId, InsurancePolicy.Status status, LocalDate date);

    List<InsurancePolicy> findByTenantIdAndStatusAndEndDateBetween(UUID tenantId, InsurancePolicy.Status status, LocalDate from, LocalDate to);

    List<InsurancePolicy> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
