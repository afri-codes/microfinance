package tz.com.microfinace.auth.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.entities.AccessChangeType;
import tz.com.microfinace.auth.entities.ApprovalStatus;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccessChangeRequestRepository extends JpaRepository<AccessChangeRequest, UUID> {
    String IN_TENANT = "(r.tenantId = :tenantId or (:tenantId is null and r.tenantId is null))";

    @Query("select r from AccessChangeRequest r where " + IN_TENANT + " and (:status is null or r.status = :status)")
    Page<AccessChangeRequest> findInTenant(@Param("tenantId") UUID tenantId, @Param("status") ApprovalStatus status, Pageable pageable);

    @Query("select r from AccessChangeRequest r where r.id = :id and " + IN_TENANT)
    Optional<AccessChangeRequest> findInTenant(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    Optional<AccessChangeRequest> findFirstByChangeTypeAndTargetIdAndStatus(AccessChangeType type, UUID targetId, ApprovalStatus status);
}
