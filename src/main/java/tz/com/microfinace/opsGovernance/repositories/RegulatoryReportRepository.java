package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.RegulatoryReport;

import java.util.UUID;

public interface RegulatoryReportRepository extends JpaRepository<RegulatoryReport, UUID> {
    java.util.List<RegulatoryReport> findByIncidentIdOrderByTenantIdAscStageAsc(UUID incidentId);

    java.util.List<RegulatoryReport> findByTenantIdOrderByDeadlineDesc(UUID tenantId);

    java.util.Optional<RegulatoryReport> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByIncidentIdAndTenantIdAndStage(UUID incidentId, UUID tenantId, RegulatoryReport.Stage stage);
}
