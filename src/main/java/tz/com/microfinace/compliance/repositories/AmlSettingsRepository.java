package tz.com.microfinace.compliance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.compliance.entities.AmlSettings;

import java.util.Optional;
import java.util.UUID;

public interface AmlSettingsRepository extends JpaRepository<AmlSettings, UUID> {
    Optional<AmlSettings> findByTenantId(UUID tenantId);
}
