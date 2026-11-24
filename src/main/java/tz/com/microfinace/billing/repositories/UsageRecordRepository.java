package tz.com.microfinace.billing.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.billing.entities.UsageRecord;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsageRecordRepository extends JpaRepository<UsageRecord, UUID> {
    Optional<UsageRecord> findByTenantIdAndPeriod(UUID tenantId, String period);

    List<UsageRecord> findTop24ByTenantIdOrderByPeriodDesc(UUID tenantId);
}
