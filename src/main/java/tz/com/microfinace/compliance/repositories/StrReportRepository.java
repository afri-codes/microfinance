package tz.com.microfinace.compliance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.compliance.entities.StrReport;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StrReportRepository extends JpaRepository<StrReport, UUID> {
    Optional<StrReport> findByIdAndTenantId(UUID id, UUID tenantId);

    List<StrReport> findByCaseIdOrderByCreatedAt(UUID caseId);

    boolean existsByTenantIdAndReportNo(UUID tenantId, String reportNo);

    long countByTenantIdAndStatusAndSubmittedAtAfter(UUID tenantId, tz.com.microfinace.compliance.entities.StrStatus status, java.time.LocalDateTime since);
}
