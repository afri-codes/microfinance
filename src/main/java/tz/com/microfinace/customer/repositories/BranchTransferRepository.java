package tz.com.microfinace.customer.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.customer.entities.BranchTransfer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BranchTransferRepository extends JpaRepository<BranchTransfer, UUID> {
    Optional<BranchTransfer> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndTransferNo(UUID tenantId, String transferNo);

    boolean existsByTenantIdAndCustomerIdAndStatus(UUID tenantId, UUID customerId, BranchTransfer.Status status);

    List<BranchTransfer> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
