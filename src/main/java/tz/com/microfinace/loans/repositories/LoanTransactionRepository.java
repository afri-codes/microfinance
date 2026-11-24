package tz.com.microfinace.loans.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.loans.entities.*;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LoanTransactionRepository extends JpaRepository<LoanTransaction, UUID> {
    Optional<LoanTransaction> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<LoanTransaction> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    boolean existsByTenantIdAndTransactionNo(UUID tenantId, String transactionNo);

    List<LoanTransaction> findByLoanIdOrderByCreatedAt(UUID loanId);

    List<LoanTransaction> findByTenantIdAndStatus(UUID tenantId, LoanTransactionStatus status);
}
