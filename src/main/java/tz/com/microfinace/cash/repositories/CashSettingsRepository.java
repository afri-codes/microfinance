package tz.com.microfinace.cash.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.cash.entities.*;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CashSettingsRepository extends JpaRepository<CashSettings, UUID> {
    Optional<CashSettings> findByTenantId(UUID tenantId);
}
