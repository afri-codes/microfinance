package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.FieldSettings;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldSettingsRepository extends JpaRepository<FieldSettings, UUID> {
    Optional<FieldSettings> findByTenantId(UUID tenantId);
}
