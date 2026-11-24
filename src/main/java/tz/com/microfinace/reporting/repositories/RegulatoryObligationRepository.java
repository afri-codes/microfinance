package tz.com.microfinace.reporting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.reporting.entities.RegulatoryObligation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegulatoryObligationRepository extends JpaRepository<RegulatoryObligation, UUID> {
    Optional<RegulatoryObligation> findByIdAndTenantId(UUID id, UUID tenantId);

    List<RegulatoryObligation> findByTenantIdOrderByTemplateCode(UUID tenantId);

    boolean existsByTenantIdAndTemplateCode(UUID tenantId, String templateCode);

    List<RegulatoryObligation> findByActiveTrue();
}
