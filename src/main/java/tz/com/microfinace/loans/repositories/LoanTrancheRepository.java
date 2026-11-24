package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.LoanTranche;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanTrancheRepository extends JpaRepository<LoanTranche, UUID> {
    Optional<LoanTranche> findByIdAndTenantId(UUID id, UUID tenantId);

    List<LoanTranche> findByLoanIdOrderByNumber(UUID loanId);
}
