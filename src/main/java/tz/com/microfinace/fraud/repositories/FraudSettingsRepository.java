package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudSettings;

import java.util.Optional;
import java.util.UUID;

public interface FraudSettingsRepository extends JpaRepository<FraudSettings, UUID> {
    Optional<FraudSettings> findByTenantId(UUID tenantId);
}
