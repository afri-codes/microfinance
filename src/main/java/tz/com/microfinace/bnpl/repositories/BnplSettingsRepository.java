package tz.com.microfinace.bnpl.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.bnpl.entities.BnplSettings;

import java.util.Optional;
import java.util.UUID;

public interface BnplSettingsRepository extends JpaRepository<BnplSettings, UUID> {
    Optional<BnplSettings> findByTenantId(UUID tenantId);
}
