package tz.com.microfinace.ecl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.ecl.entities.EclSettings;

import java.util.Optional;
import java.util.UUID;

public interface EclSettingsRepository extends JpaRepository<EclSettings, UUID> {
    Optional<EclSettings> findByTenantId(UUID tenantId);
}
