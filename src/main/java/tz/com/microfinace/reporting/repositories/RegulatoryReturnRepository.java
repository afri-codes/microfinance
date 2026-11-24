package tz.com.microfinace.reporting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.reporting.entities.RegulatoryReturn;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegulatoryReturnRepository extends JpaRepository<RegulatoryReturn, UUID> {
    Optional<RegulatoryReturn> findByIdAndTenantId(UUID id, UUID tenantId);

    List<RegulatoryReturn> findByTenantIdAndTemplateCodeAndPeriodOrderByVersionDesc(UUID tenantId, String templateCode, String period);

    List<RegulatoryReturn> findByTenantIdAndPeriod(UUID tenantId, String period);

    List<RegulatoryReturn> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
