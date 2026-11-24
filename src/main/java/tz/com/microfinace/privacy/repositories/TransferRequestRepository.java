package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.TransferRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferRequestRepository extends JpaRepository<TransferRequest, UUID> {
    Optional<TransferRequest> findByIdAndTenantId(UUID id, UUID tenantId);

    List<TransferRequest> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<TransferRequest> findByTenantIdAndRecipientCodeAndStatus(UUID tenantId, String recipientCode, TransferRequest.Status status);

    boolean existsByTenantIdAndRequestNo(UUID tenantId, String requestNo);
}
