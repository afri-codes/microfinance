package tz.com.microfinace.remittances.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.remittances.entities.PartnerSettlement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PartnerSettlementRepository extends JpaRepository<PartnerSettlement, UUID> {
    Optional<PartnerSettlement> findByIdAndTenantId(UUID id, UUID tenantId);

    List<PartnerSettlement> findByTenantIdAndPartnerIdAndStatus(UUID tenantId, UUID partnerId, PartnerSettlement.Status status);

    List<PartnerSettlement> findByTenantIdAndStatus(UUID tenantId, PartnerSettlement.Status status);

    List<PartnerSettlement> findTop200ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
