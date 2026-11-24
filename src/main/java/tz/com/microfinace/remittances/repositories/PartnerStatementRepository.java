package tz.com.microfinace.remittances.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.remittances.entities.PartnerStatement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PartnerStatementRepository extends JpaRepository<PartnerStatement, UUID> {
    Optional<PartnerStatement> findByIdAndTenantId(UUID id, UUID tenantId);

    List<PartnerStatement> findTop100ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
