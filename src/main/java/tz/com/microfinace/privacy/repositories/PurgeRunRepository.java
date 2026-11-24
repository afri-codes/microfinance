package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.PurgeRun;

import java.util.List;
import java.util.UUID;

public interface PurgeRunRepository extends JpaRepository<PurgeRun, UUID> {
    List<PurgeRun> findTop24ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
