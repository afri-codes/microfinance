package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.LoanRestructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanRestructureRepository extends JpaRepository<LoanRestructure, UUID> {
    Optional<LoanRestructure> findByIdAndTenantId(UUID id, UUID tenantId);

    List<LoanRestructure> findByTenantIdAndLoanIdOrderByCreatedAt(UUID tenantId, UUID loanId);

    List<LoanRestructure> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, LoanRestructure.Status status);

    boolean existsByTenantIdAndLoanIdAndStatusAndRegulatoryReliefTrueAndAppliedOnAfter(UUID tenantId, UUID loanId, LoanRestructure.Status status,
                                                                                    java.time.LocalDate after);

    boolean existsByTenantIdAndLoanIdAndStatusIn(UUID tenantId, UUID loanId, Collection<LoanRestructure.Status> statuses);
}
