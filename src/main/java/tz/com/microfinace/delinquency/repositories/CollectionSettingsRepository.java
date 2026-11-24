package tz.com.microfinace.delinquency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.delinquency.entities.CollectionSettings;

import java.util.Optional;
import java.util.UUID;

public interface CollectionSettingsRepository extends JpaRepository<CollectionSettings, UUID> {
    Optional<CollectionSettings> findByTenantId(UUID tenantId);
}
