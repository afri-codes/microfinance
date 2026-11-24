package tz.com.microfinace.valueChain.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.valueChain.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VcDeliveryRepository extends JpaRepository<VcDelivery, UUID> {
    Optional<VcDelivery> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<VcDelivery> findByTenantIdAndDeliveryNoteNo(UUID tenantId, String no);
    List<VcDelivery> findByAgreementIdOrderByDeliveredOn(UUID agreementId);
    List<VcDelivery> findByTenantIdAndStatus(UUID tenantId, VcDelivery.Status status);
}
