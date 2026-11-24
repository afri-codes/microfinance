package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.LoanWriteOff;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanWriteOffRepository extends JpaRepository<LoanWriteOff, UUID> {
    Optional<LoanWriteOff> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<LoanWriteOff> findFirstByTenantIdAndLoanIdAndStatusIn(UUID tenantId, UUID loanId, java.util.Collection<LoanWriteOff.Status> statuses);

    List<LoanWriteOff> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, LoanWriteOff.Status status);

    List<LoanWriteOff> findByTenantIdAndDecidedAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
