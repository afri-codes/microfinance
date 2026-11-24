package tz.com.microfinace.remittances.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.remittances.entities.RemittancePartner;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RemittancePartnerRepository extends JpaRepository<RemittancePartner, UUID> {
    Optional<RemittancePartner> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<RemittancePartner> findFirstByTenantIdAndClientIdAndStatus(UUID tenantId, String clientId, RemittancePartner.Status status);

    List<RemittancePartner> findByTenantIdOrderByName(UUID tenantId);
}
