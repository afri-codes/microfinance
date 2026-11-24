package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.DebtBurdenSettings;

import java.util.Optional;
import java.util.UUID;

public interface DebtBurdenSettingsRepository extends JpaRepository<DebtBurdenSettings, UUID> {
    Optional<DebtBurdenSettings> findByTenantId(UUID tenantId);
}
