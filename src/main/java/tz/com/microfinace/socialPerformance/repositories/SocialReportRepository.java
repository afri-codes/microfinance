package tz.com.microfinace.socialPerformance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.socialPerformance.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SocialReportRepository extends JpaRepository<SocialReport, UUID> {
    Optional<SocialReport> findByIdAndTenantId(UUID id, UUID tenantId);
    List<SocialReport> findByTenantIdAndPeriodOrderByVersionDesc(UUID tenantId, String period);
    List<SocialReport> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
