package tz.com.microfinace.tenant.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.tenant.entities.RequestStatus;
import tz.com.microfinace.tenant.entities.TenantStatusRequest;

import java.util.UUID;

@Repository
public interface TenantStatusRequestRepository extends JpaRepository<TenantStatusRequest, UUID> {
    boolean existsByTenantIdAndStatus(UUID tenantId, RequestStatus status);

    Page<TenantStatusRequest> findByStatus(RequestStatus status, Pageable pageable);
}
