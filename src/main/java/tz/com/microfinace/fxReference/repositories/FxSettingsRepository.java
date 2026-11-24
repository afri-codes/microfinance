package tz.com.microfinace.fxReference.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fxReference.entities.FxSettings;

import java.util.Optional;
import java.util.UUID;

public interface FxSettingsRepository extends JpaRepository<FxSettings, UUID> {
    Optional<FxSettings> findByTenantId(UUID tenantId);
}
