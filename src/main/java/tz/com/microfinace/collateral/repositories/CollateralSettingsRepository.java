package tz.com.microfinace.collateral.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.collateral.entities.CollateralSettings;

import java.util.Optional;
import java.util.UUID;

public interface CollateralSettingsRepository extends JpaRepository<CollateralSettings, UUID> {
    Optional<CollateralSettings> findByTenantId(UUID tenantId);
}
