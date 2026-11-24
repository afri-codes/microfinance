package tz.com.microfinace.customer.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.entities.CustomerStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every method takes the tenant: an institution never sees another institution's customers. */
@Repository
public interface CustomerRepository extends JpaRepository<Customer, UUID> {
    Optional<Customer> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Customer> findByIdInAndTenantId(Collection<UUID> ids, UUID tenantId);

    boolean existsByTenantIdAndCustomerNo(UUID tenantId, String customerNo);

    Optional<Customer> findByTenantIdAndCustomerNo(UUID tenantId, String customerNo);

    /** Open customers holding this ID number (exact match blocks a new record); matched on the blind index. */
    @Query("select c from Customer c where c.tenantId = :tenantId and c.idNumberIndex = :idNumberIndex and c.status <> 'CLOSED'")
    List<Customer> findOpenByIdNumber(@Param("tenantId") UUID tenantId, @Param("idNumberIndex") String idNumberIndex);

    /** Matched on the blind indexes of the normalised phone and email. */
    @Query("select c from Customer c where c.tenantId = :tenantId and c.status <> 'CLOSED'"
            + " and (c.phoneIndex = :phoneIndex or (:emailIndex is not null and c.emailIndex = :emailIndex))")
    List<Customer> findOpenByPhoneOrEmail(@Param("tenantId") UUID tenantId, @Param("phoneIndex") String phoneIndex,
                                         @Param("emailIndex") String emailIndex);



    @Query("select c.id from Customer c where c.tenantId = :tenantId and c.status = 'CLOSED' and c.erasedAt is null")
    List<UUID> findClosedNotErased(@Param("tenantId") UUID tenantId);

    @Query("select count(c) from Customer c where c.tenantId = :tenantId and c.branchId = :branchId and c.status <> 'CLOSED'")
    long countOpenInBranch(@Param("tenantId") UUID tenantId, @Param("branchId") UUID branchId);

    @Query("select c from Customer c where c.tenantId = :tenantId and c.officerId = :officerId and c.status <> 'CLOSED'")
    List<Customer> findOpenByOfficer(@Param("tenantId") UUID tenantId, @Param("officerId") UUID officerId);

    @Query("select c.id from Customer c where c.tenantId = :tenantId and c.status <> 'CLOSED' order by c.id")
    Page<UUID> findOpenIds(@Param("tenantId") UUID tenantId, Pageable pageable);

    /**
     * q matches customer number, ID number or phone exactly (on their blind indexes), or the name: every word of q is the
     * start of a word of the name (on the blind-indexed name tokens; nameWords is how many distinct words q has). Parameters used
     * inside functions are cast to text: PostgreSQL cannot type a null parameter there and would treat it as bytea.
     */
    @Query("select c from Customer c where c.tenantId = :tenantId"
            + " and (:status is null or c.status = :status)"
            + " and (:branchId is null or c.branchId = :branchId)"
            + " and (:q is null or c.customerNo = upper(cast(:q as String)) or c.idNumberIndex = :idNumberIndex or c.phoneIndex = :phoneIndex"
            + "      or (:nameWords > 0 and (select count(distinct t) from Customer c2 join c2.nameTokens t where c2.id = c.id and t in :nameTokens) = :nameWords))")
    Page<Customer> search(@Param("tenantId") UUID tenantId, @Param("q") String q, @Param("idNumberIndex") String idNumberIndex,
                          @Param("phoneIndex") String phoneIndex, @Param("nameTokens") java.util.Collection<String> nameTokens, @Param("nameWords") long nameWords,
                          @Param("status") CustomerStatus status, @Param("branchId") UUID branchId, Pageable pageable);
}
