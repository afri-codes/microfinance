package tz.com.microfinace.selfService.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.selfService.entities.SelfServicePayment;

import java.util.Optional;
import java.util.UUID;

public interface SelfServicePaymentRepository extends JpaRepository<SelfServicePayment, UUID> {
    Optional<SelfServicePayment> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    Optional<SelfServicePayment> findByTenantIdAndCollectionId(UUID tenantId, UUID collectionId);
}
