package tz.com.microfinace.customer.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.customer.entities.ChangeRequestStatus;
import tz.com.microfinace.customer.entities.CustomerChangeRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CustomerChangeRequestRepository extends JpaRepository<CustomerChangeRequest, UUID> {
    Optional<CustomerChangeRequest> findByIdAndTenantId(UUID id, UUID tenantId);

    Page<CustomerChangeRequest> findByTenantId(UUID tenantId, Pageable pageable);

    Page<CustomerChangeRequest> findByTenantIdAndStatus(UUID tenantId, ChangeRequestStatus status, Pageable pageable);

    List<CustomerChangeRequest> findByCustomerIdAndStatus(UUID customerId, ChangeRequestStatus status);

    boolean existsByCustomerIdAndStatus(UUID customerId, ChangeRequestStatus status);
}
