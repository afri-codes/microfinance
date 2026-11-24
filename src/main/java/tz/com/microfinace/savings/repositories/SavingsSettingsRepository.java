package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.savings.entities.SavingsSettings;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SavingsSettingsRepository extends JpaRepository<SavingsSettings, UUID> {
    Optional<SavingsSettings> findByTenantId(UUID tenantId);
}
