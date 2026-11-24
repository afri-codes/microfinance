package tz.com.microfinace.compliance.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.compliance.entities.AmlCase;
import tz.com.microfinace.compliance.entities.CaseStatus;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AmlCaseRepository extends JpaRepository<AmlCase, UUID> {
    Optional<AmlCase> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<AmlCase> findFirstByTenantIdAndCustomerIdAndStatusIn(UUID tenantId, UUID customerId, Collection<CaseStatus> statuses);

    Page<AmlCase> findByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<CaseStatus> statuses, Pageable pageable);

    boolean existsByTenantIdAndCaseNo(UUID tenantId, String caseNo);
}
