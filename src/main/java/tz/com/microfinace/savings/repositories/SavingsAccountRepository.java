package tz.com.microfinace.savings.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.savings.entities.SavingsAccount;
import tz.com.microfinace.savings.entities.SavingsAccountStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every method takes the tenant, except the job's list of institutions. */
@Repository
public interface SavingsAccountRepository extends JpaRepository<SavingsAccount, UUID> {
    Optional<SavingsAccount> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<SavingsAccount> findByTenantIdAndAccountNo(UUID tenantId, String accountNo);

    boolean existsByTenantIdAndAccountNo(UUID tenantId, String accountNo);

    boolean existsByTenantIdAndCustomerIdAndProductIdAndStatusNot(UUID tenantId, UUID customerId, UUID productId, SavingsAccountStatus status);

    @Query("select a from SavingsAccount a where a.tenantId = :tenantId and (:customerId is null or a.customerId = :customerId)"
            + " and (:status is null or a.status = :status) and (:branchId is null or a.branchId = :branchId) order by a.createdAt desc")
    Page<SavingsAccount> search(@Param("tenantId") UUID tenantId, @Param("customerId") UUID customerId,
                                @Param("status") SavingsAccountStatus status, @Param("branchId") UUID branchId, Pageable pageable);

    List<SavingsAccount> findByTenantIdAndStatusInOrderByAccountNo(UUID tenantId, Collection<SavingsAccountStatus> statuses);

    @Query("select distinct a.tenantId from SavingsAccount a where a.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED")
    List<UUID> findTenantsWithOpenAccounts();

    @Query("select count(a) from SavingsAccount a where a.tenantId = :tenantId and a.branchId = :branchId"
            + " and a.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED")
    long countOpenInBranch(@Param("tenantId") UUID tenantId, @Param("branchId") UUID branchId);

    @Query("select a from SavingsAccount a where a.tenantId = :tenantId and a.customerId = :customerId"
            + " and a.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED")
    List<SavingsAccount> findOpenByCustomer(@Param("tenantId") UUID tenantId, @Param("customerId") UUID customerId);
}
