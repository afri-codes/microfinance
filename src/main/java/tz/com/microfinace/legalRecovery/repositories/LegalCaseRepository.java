package tz.com.microfinace.legalRecovery.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.legalRecovery.entities.LegalCase;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LegalCaseRepository extends JpaRepository<LegalCase, UUID> {
    Optional<LegalCase> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndCaseNo(UUID tenantId, String caseNo);

    boolean existsByTenantIdAndLoanIdAndStatusIn(UUID tenantId, UUID loanId, Collection<LegalCase.Status> statuses);

    List<LegalCase> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
