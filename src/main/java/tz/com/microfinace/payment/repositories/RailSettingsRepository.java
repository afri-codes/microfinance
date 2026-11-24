package tz.com.microfinace.payment.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payment.entities.RailSettings;

import java.util.Optional;
import java.util.UUID;

public interface RailSettingsRepository extends JpaRepository<RailSettings, UUID> {
    Optional<RailSettings> findByTenantId(UUID tenantId);
}
