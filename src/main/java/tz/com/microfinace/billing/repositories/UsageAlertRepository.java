package tz.com.microfinace.billing.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.billing.entities.UsageAlert;

import java.util.List;
import java.util.UUID;

public interface UsageAlertRepository extends JpaRepository<UsageAlert, UUID> {
    boolean existsByTenantIdAndPeriodAndResourceAndLevel(UUID tenantId, String period, String resource, int level);

    List<UsageAlert> findByTenantIdAndPeriodOrderByCreatedAt(UUID tenantId, String period);
}
