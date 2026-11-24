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
public interface LoanRepository extends JpaRepository<Loan, UUID> {
    Optional<Loan> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Loan> findByTenantIdAndLoanNo(UUID tenantId, String loanNo);

    boolean existsByTenantIdAndLoanNo(UUID tenantId, String loanNo);

    long countByTenantIdAndCustomerId(UUID tenantId, UUID customerId);

    List<Loan> findByTenantIdAndCustomerIdAndStatus(UUID tenantId, UUID customerId, LoanStatus status);

    List<Loan> findByTenantIdAndStatus(UUID tenantId, LoanStatus status);

    List<Loan> findByTenantIdAndGroupId(UUID tenantId, UUID groupId);

    long countByTenantIdAndBranchIdAndStatus(UUID tenantId, UUID branchId, LoanStatus status);

    @Query("select l from Loan l where l.tenantId = :tenantId and (:status is null or l.status = :status)"
            + " and (:customerId is null or l.customerId = :customerId) and (:branchId is null or l.branchId = :branchId) order by l.createdAt desc")
    Page<Loan> search(@Param("tenantId") UUID tenantId, @Param("status") LoanStatus status, @Param("customerId") UUID customerId,
                      @Param("branchId") UUID branchId, Pageable pageable);

    @Query("select distinct l.tenantId from Loan l where l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE")
    List<UUID> findTenantsWithActiveLoans();

    /** Murabaha loans no longer active that still carry deferred profit (BP-67): released at end of day. */
    @org.springframework.data.jpa.repository.Query("select l from Loan l where l.tenantId = :tenantId and l.deferredProfit <> 0"
            + " and l.status <> tz.com.microfinace.loans.entities.LoanStatus.ACTIVE")
    List<Loan> findClosedWithDeferredProfit(@org.springframework.data.repository.query.Param("tenantId") UUID tenantId);
}
