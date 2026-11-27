package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.PrivilegedAccessGrant;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PrivilegedAccessGrantRepository extends JpaRepository<PrivilegedAccessGrant, UUID> {
    List<PrivilegedAccessGrant> findByStatusAndEndsAtBefore(PrivilegedAccessGrant.Status status, LocalDateTime before);

    List<PrivilegedAccessGrant> findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<PrivilegedAccessGrant.Status> statuses);

    List<PrivilegedAccessGrant> findTop200ByTenantIdAndBreakGlassTrueAndReviewedByIsNullOrderByCreatedAt(UUID tenantId);
}
