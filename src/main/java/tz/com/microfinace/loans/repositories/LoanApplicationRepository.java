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
public interface LoanApplicationRepository extends JpaRepository<LoanApplication, UUID> {
    Optional<LoanApplication> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndApplicationNo(UUID tenantId, String applicationNo);

    boolean existsByTenantIdAndRefinancesLoanIdAndStatusIn(UUID tenantId, UUID refinancesLoanId, java.util.Collection<ApplicationStatus> statuses);

    List<LoanApplication> findByTenantIdAndCustomerIdAndProductIdAndStatusIn(UUID tenantId, UUID customerId, UUID productId,
                                                                             Collection<ApplicationStatus> statuses);

    @Query("select a from LoanApplication a where a.tenantId = :tenantId and (:status is null or a.status = :status)"
            + " and (:customerId is null or a.customerId = :customerId) and (:branchId is null or a.branchId = :branchId) order by a.createdAt desc")
    Page<LoanApplication> search(@Param("tenantId") UUID tenantId, @Param("status") ApplicationStatus status, @Param("customerId") UUID customerId,
                                 @Param("branchId") UUID branchId, Pageable pageable);

    List<LoanApplication> findByTenantIdAndStatusIn(UUID tenantId, Collection<ApplicationStatus> statuses);

    List<LoanApplication> findByStatusAndDecisionDueAtBeforeAndEscalatedAtIsNull(ApplicationStatus status, java.time.LocalDateTime dueBefore);

    /** Applications where the customer stands as a guarantor (BP-19, FR-CHN-04). */
    @org.springframework.data.jpa.repository.Query("select distinct a from LoanApplication a join a.guarantors g where a.tenantId = ?1 and g.customerId = ?2 and a.status in ?3")
    List<LoanApplication> findGuaranteedBy(UUID tenantId, UUID customerId, java.util.Collection<ApplicationStatus> statuses);
}
