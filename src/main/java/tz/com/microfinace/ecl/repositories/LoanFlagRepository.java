package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.LoanFlag;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanFlagRepository extends JpaRepository<LoanFlag, UUID> {
    Optional<LoanFlag> findByIdAndTenantId(UUID id, UUID tenantId);

    List<LoanFlag> findByTenantIdAndClearedAtIsNullOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndLoanIdAndKindAndClearedAtIsNull(UUID tenantId, UUID loanId, LoanFlag.Kind kind);
}
