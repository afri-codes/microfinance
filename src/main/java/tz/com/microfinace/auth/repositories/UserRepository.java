package tz.com.microfinace.auth.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.entities.User;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findByActivationToken(String token);

    /** Users of one tenant; a null tenantId means the platform operator's own staff. */
    @Query("select u from User u where (u.tenantId = :tenantId or (:tenantId is null and u.tenantId is null))"
            + " and (:status is null or u.approvalStatus = :status)")
    Page<User> findInTenant(@Param("tenantId") UUID tenantId, @Param("status") ApprovalStatus status, Pageable pageable);

    @Query("select u from User u where u.id = :id and (u.tenantId = :tenantId or (:tenantId is null and u.tenantId is null))")
    Optional<User> findInTenant(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    List<User> findByTenantId(UUID tenantId);

    boolean existsByRolesContaining(Role role);

    long countByTenantIdIsNull();

    long countByTenantIdAndBranchIdAndApprovalStatusNot(UUID tenantId, UUID branchId, ApprovalStatus status);
}
